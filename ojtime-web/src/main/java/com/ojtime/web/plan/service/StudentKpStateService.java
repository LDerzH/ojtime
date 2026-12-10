package com.ojtime.web.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.plan.dto.RetestFailRequest;
import com.ojtime.web.plan.dto.StudentKpDetailVO;
import com.ojtime.web.plan.dto.StudentKpLogVO;
import com.ojtime.web.plan.dto.StudentKpStateBatchRequest;
import com.ojtime.web.plan.dto.StudentKpStateVO;
import com.ojtime.web.plan.entity.Kp;
import com.ojtime.web.plan.entity.KpPrereq;
import com.ojtime.web.plan.entity.StudentKp;
import com.ojtime.web.plan.entity.StudentKpLog;
import com.ojtime.web.plan.enums.KpState;
import com.ojtime.web.plan.enums.LogReason;
import com.ojtime.web.plan.mapper.ClassKpTaughtMapper;
import com.ojtime.web.plan.mapper.KpMapper;
import com.ojtime.web.plan.mapper.KpPrereqMapper;
import com.ojtime.web.plan.mapper.PlanLockMapper;
import com.ojtime.web.plan.mapper.StudentKpLogMapper;
import com.ojtime.web.plan.mapper.StudentKpMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 学生知识点四态状态机（方案 §4.1 / §4.3）—— B3 骨架。
 *
 * <p>本批实现<b>不依赖评测回调</b>的全部迁移：</p>
 * <ul>
 *   <li>懒建：无 student_kp 行语义=unlearned，首次事件才 insert 默认行；</li>
 *   <li>unlearned → learning：已讲授（多班并集）且全部前置为 mastered/retest，或教练手动放开；</li>
 *   <li>任意 → 任意：教练手动批量改（设起点 / 纠偏），逐格写日志；</li>
 *   <li>retest → learning：复测失败（{@link #retestFailFromJudge} 供 B5 回调，
 *       HTTP 入口供教练手动处理），solved/solvedAdv 清零、failStreak 不变；</li>
 *   <li>下游开放 {@link #openDownstream}：讲授 / 手动改状态 / 批量设起点后触发，
 *       只做 unlearned → learning，<b>前置回退不收回</b>已开放格子。</li>
 * </ul>
 *
 * <p>并发：所有写入口先取学生级事务咨询锁（{@link PlanLockMapper}，同事务可重入），
 * 状态行再 FOR UPDATE；批量场景学生 id 升序加锁防死锁。</p>
 */
@Service
public class StudentKpStateService {

    /** 前置满足开放条件的状态：掌握或待复测（方案 §4.3）。 */
    private static final Set<String> PREREQ_OK_STATES = Set.of(KpState.MASTERED, KpState.RETEST);

    /** 批量改状态 reason 白名单。 */
    private static final Set<String> BATCH_REASONS =
            Set.of(LogReason.MANUAL, LogReason.INIT, LogReason.BATCH_INIT);

    private final StudentKpMapper studentKpMapper;
    private final StudentKpLogMapper logMapper;
    private final KpMapper kpMapper;
    private final KpPrereqMapper prereqMapper;
    private final ClassKpTaughtMapper taughtMapper;
    private final PlanLockMapper planLockMapper;
    private final UserMapper userMapper;

    public StudentKpStateService(StudentKpMapper studentKpMapper,
                                 StudentKpLogMapper logMapper,
                                 KpMapper kpMapper,
                                 KpPrereqMapper prereqMapper,
                                 ClassKpTaughtMapper taughtMapper,
                                 PlanLockMapper planLockMapper,
                                 UserMapper userMapper) {
        this.studentKpMapper = studentKpMapper;
        this.logMapper = logMapper;
        this.kpMapper = kpMapper;
        this.prereqMapper = prereqMapper;
        this.taughtMapper = taughtMapper;
        this.planLockMapper = planLockMapper;
        this.userMapper = userMapper;
    }

    // ================================================================
    // 懒建 / 行锁 / 统一状态迁移
    // ================================================================

    /**
     * 取学生某知识点状态行并加行锁；无行则懒建默认 unlearned 行后再锁取。
     * 调用方必须已持（或随后即取）该生咨询锁。
     */
    public StudentKp selectOrCreate(Long studentId, Long kpId) {
        StudentKp existing = studentKpMapper.lockOne(studentId, kpId);
        if (existing != null) {
            return existing;
        }
        StudentKp row = new StudentKp();
        row.setStudentId(studentId);
        row.setKpId(kpId);
        row.setState(KpState.UNLEARNED);
        row.setSolved(0);
        row.setSolvedAdv(0);
        row.setFailStreak(0);
        OffsetDateTime now = OffsetDateTime.now();
        row.setStateSince(now);
        studentKpMapper.insert(row);
        return studentKpMapper.lockOne(studentId, kpId);
    }

    /** 只读有效状态：无行 = unlearned（不写库）。 */
    public String effectiveState(Long studentId, Long kpId) {
        StudentKp row = studentKpMapper.findOne(studentId, kpId);
        return row == null ? KpState.UNLEARNED : row.getState();
    }

    /**
     * 统一状态迁移：更新 state/state_since 并写 student_kp_log。
     *
     * @return true=发生迁移并写日志；false=目标态与当前态相同，不写日志
     */
    public boolean changeState(StudentKp skp, String toState, String reason,
                               Long operatorId, Long submissionId, String note) {
        if (!KpState.isValid(toState)) {
            throw new IllegalArgumentException("非法目标状态：" + toState);
        }
        if (Objects.equals(skp.getState(), toState)) {
            return false;
        }
        String from = skp.getState();
        OffsetDateTime now = OffsetDateTime.now();
        skp.setState(toState);
        skp.setStateSince(now);
        skp.setUpdatedAt(now);
        studentKpMapper.updateById(skp);

        StudentKpLog log = new StudentKpLog();
        log.setStudentId(skp.getStudentId());
        log.setKpId(skp.getKpId());
        log.setFromState(from);
        log.setToState(toState);
        log.setSubmissionId(submissionId);
        log.setOperatorId(operatorId);
        log.setReason(reason);
        log.setNote(note);
        logMapper.insert(log);
        return true;
    }

    // ================================================================
    // 下游开放检查（方案 §4.3）
    // ================================================================

    /**
     * 事件入口：加学生咨询锁后跑下游开放检查。
     *
     * @param studentId  学生
     * @param touchedKpIds 本次事件直接影响的知识点（讲授勾选 / 手动改状态的点）；
     *                     null = 全量检查（B4/B5 防御性调用）
     * @param operatorId 触发教练（自动开放时可空）
     * @param note       日志备注
     * @return 本次实际开放（unlearned → learning）的知识点 id
     */
    @Transactional
    public List<Long> openDownstreamLocked(Long studentId, List<Long> touchedKpIds,
                                           Long operatorId, String note) {
        planLockMapper.lockStudent(PlanLockMapper.PLAN_LOCK_KEY, studentId);
        return openDownstream(studentId, touchedKpIds, operatorId, note);
    }

    /**
     * 下游开放检查（调用方已持咨询锁）。
     *
     * <p>性能保护（不全表扫）：</p>
     * <ol>
     *   <li>候选集 = 受影响知识点在前置图上的<b>下游闭包</b> ∩ 该生多班讲授并集；</li>
     *   <li>只对候选格判断，且已是 learning/retest/mastered 的格子直接跳过；</li>
     *   <li>前置图 40~60 节点全量驻留内存，闭包 BFS 成本可忽略。</li>
     * </ol>
     *
     * <p><b>前置回退不收回</b>：本方法只可能写 unlearned → learning，
     * 绝不反向修改任何非 unlearned 格子。</p>
     */
    public List<Long> openDownstream(Long studentId, List<Long> touchedKpIds,
                                     Long operatorId, String note) {
        List<Kp> aliveKps = kpMapper.selectList(new LambdaQueryWrapper<Kp>().eq(Kp::getDeleted, false));
        Map<Long, Kp> kpById = new HashMap<>();
        for (Kp k : aliveKps) {
            kpById.put(k.getId(), k);
        }
        // 前置图（仅存活节点）：kp → 它的前置集合；反向：前置 → 下游集合
        Map<Long, Set<Long>> prereqOf = new HashMap<>();
        Map<Long, Set<Long>> dependentsOf = new HashMap<>();
        for (KpPrereq edge : prereqMapper.selectList(null)) {
            if (!kpById.containsKey(edge.getKpId()) || !kpById.containsKey(edge.getPrereqKpId())) {
                continue;
            }
            prereqOf.computeIfAbsent(edge.getKpId(), k -> new HashSet<>()).add(edge.getPrereqKpId());
            dependentsOf.computeIfAbsent(edge.getPrereqKpId(), k -> new HashSet<>()).add(edge.getKpId());
        }

        Set<Long> taught = new HashSet<>(taughtMapper.taughtKpIdsByStudent(studentId));
        taught.retainAll(kpById.keySet());

        Set<Long> candidates;
        if (touchedKpIds == null) {
            // 全量防御性检查：只看已讲授点
            candidates = new HashSet<>(taught);
        } else {
            // 链路收敛：受影响点自身 + 下游闭包，再与讲授并集相交
            candidates = new HashSet<>();
            List<Long> roots = new ArrayList<>();
            for (Long id : touchedKpIds) {
                if (kpById.containsKey(id)) {
                    roots.add(id);
                }
            }
            Set<Long> seen = new HashSet<>(roots);
            List<Long> queue = new ArrayList<>(roots);
            while (!queue.isEmpty()) {
                Long cur = queue.remove(0);
                for (Long dep : dependentsOf.getOrDefault(cur, Set.of())) {
                    if (seen.add(dep)) {
                        queue.add(dep);
                    }
                }
            }
            seen.retainAll(taught);
            candidates = seen;
        }

        List<Long> opened = new ArrayList<>();
        final Set<Long> finalCandidates = candidates;
        List<Kp> ordered = aliveKps.stream()
                .filter(k -> finalCandidates.contains(k.getId()))
                .sorted(Comparator.comparing(Kp::getSortOrder, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Kp::getId))
                .toList();
        for (Kp kp : ordered) {
            StudentKp probe = studentKpMapper.findOne(studentId, kp.getId());
            if (probe != null && !KpState.UNLEARNED.equals(probe.getState())) {
                continue; // 已开放/待复测/掌握：绝不收回
            }
            boolean prereqOk = true;
            for (Long preId : prereqOf.getOrDefault(kp.getId(), Set.of())) {
                String preState = effectiveState(studentId, preId);
                if (!PREREQ_OK_STATES.contains(preState)) {
                    prereqOk = false;
                    break;
                }
            }
            if (!prereqOk) {
                continue;
            }
            // 持锁懒建并迁移（咨询锁已在本事务持有，selectOrCreate 内的行锁双保险）
            StudentKp locked = selectOrCreate(studentId, kp.getId());
            if (KpState.UNLEARNED.equals(locked.getState())
                    && changeState(locked, KpState.LEARNING, LogReason.OPEN,
                    operatorId, null, note)) {
                opened.add(kp.getId());
            }
        }
        return opened;
    }

    // ================================================================
    // 教练批量改状态 / 设起点（方案 §3.3 ⑨）
    // ================================================================

    /** 批量设起点 / 手动改状态：多学生 × 多知识点，单事务，逐学生加锁 + 事后开放检查。 */
    @Audit(action = "plan.kpstate.batch", targetType = "user")
    @Transactional
    public Map<String, Object> batchSetState(StudentKpStateBatchRequest req, CurrentUser operator) {
        PermissionService.require(PermKeys.PLAN_STATE_MANAGE, "仅管理员可手动修改掌握状态");
        if (req == null || req.getItems() == null || req.getItems().isEmpty()) {
            throw new IllegalArgumentException("items 不能为空");
        }
        String reason = req.getReason() == null || req.getReason().isBlank()
                ? LogReason.BATCH_INIT : req.getReason().trim();
        if (!BATCH_REASONS.contains(reason)) {
            throw new IllegalArgumentException("reason 仅支持 manual / init / batch_init");
        }

        Set<Long> studentIdSet = new LinkedHashSet<>();
        Set<Long> kpIdSet = new LinkedHashSet<>();
        for (StudentKpStateBatchRequest.Item item : req.getItems()) {
            if (item == null || item.getStudentIds() == null || item.getStudentIds().isEmpty()
                    || item.getKpIds() == null || item.getKpIds().isEmpty()) {
                throw new IllegalArgumentException("每个 item 必须包含 studentIds 与 kpIds");
            }
            if (!KpState.isValid(item.getToState())) {
                throw new IllegalArgumentException("非法目标状态：" + item.getToState());
            }
            studentIdSet.addAll(item.getStudentIds());
            kpIdSet.addAll(item.getKpIds());
        }
        requireStudentsExist(studentIdSet);
        requireKpsExist(kpIdSet);

        long cellsRequested = 0;
        long changed = 0;
        long noop = 0;
        List<Long> sortedStudentIds = new ArrayList<>(studentIdSet);
        sortedStudentIds.sort(Comparator.naturalOrder()); // 锁顺序纪律：升序获锁防死锁

        for (Long sid : sortedStudentIds) {
            planLockMapper.lockStudent(PlanLockMapper.PLAN_LOCK_KEY, sid);
            for (StudentKpStateBatchRequest.Item item : req.getItems()) {
                if (!item.getStudentIds().contains(sid)) {
                    continue;
                }
                for (Long kpId : item.getKpIds()) {
                    cellsRequested++;
                    StudentKp probe = studentKpMapper.findOne(sid, kpId);
                    // 无行且目标就是未学：语义上已满足，不建行、不写日志
                    if (probe == null && KpState.UNLEARNED.equals(item.getToState())) {
                        noop++;
                        continue;
                    }
                    StudentKp locked = selectOrCreate(sid, kpId);
                    if (changeState(locked, item.getToState(), reason,
                            operator.id(), null, req.getNote())) {
                        changed++;
                    } else {
                        noop++;
                    }
                }
            }
            // 事件后开放检查（只在受影响链路上收敛，不会全表扫）
            List<Long> opened = openDownstream(sid, new ArrayList<>(kpIdSet),
                    operator.id(), "教练批量改状态触发下游开放检查");
            changed += opened.size();
        }

        Map<String, Object> result = new HashMap<>();
        result.put("students", sortedStudentIds.size());
        result.put("cellsRequested", cellsRequested);
        result.put("changed", changed);
        result.put("noop", noop);
        return result;
    }

    // ================================================================
    // 复测失败（retest → learning；B5 评测回调复用同一内核）
    // ================================================================

    /** 教练手动批量登记复测失败（权限 plan.state.manage）。 */
    @Audit(action = "plan.kpstate.retest-fail", targetType = "user")
    @Transactional
    public Map<String, Object> retestFail(RetestFailRequest req, CurrentUser operator) {
        PermissionService.require(PermKeys.PLAN_STATE_MANAGE, "仅管理员可登记复测失败");
        if (req == null || req.getStudentIds() == null || req.getStudentIds().isEmpty()
                || req.getKpIds() == null || req.getKpIds().isEmpty()) {
            throw new IllegalArgumentException("studentIds 与 kpIds 不能为空");
        }
        Set<Long> studentIdSet = new LinkedHashSet<>(req.getStudentIds());
        Set<Long> kpIdSet = new LinkedHashSet<>(req.getKpIds());
        requireStudentsExist(studentIdSet);
        requireKpsExist(kpIdSet);

        List<Long> sortedStudentIds = new ArrayList<>(studentIdSet);
        sortedStudentIds.sort(Comparator.naturalOrder());
        long changed = 0;
        for (Long sid : sortedStudentIds) {
            planLockMapper.lockStudent(PlanLockMapper.PLAN_LOCK_KEY, sid);
            for (Long kpId : kpIdSet) {
                StudentKp locked = studentKpMapper.lockOne(sid, kpId);
                if (locked == null || !KpState.RETEST.equals(locked.getState())) {
                    Kp kp = kpMapper.selectById(kpId);
                    throw new IllegalArgumentException("学生 " + sid + " 的知识点「"
                            + (kp == null ? kpId : kp.getName()) + "」当前不是待复测状态，不能登记复测失败");
                }
                if (applyRetestFail(locked, operator.id(), null, req.getNote())) {
                    changed++;
                }
            }
        }
        return Map.of("changed", changed);
    }

    /**
     * 评测回调内核（B5 挂接；本批先落地并由回归覆盖）。
     *
     * <p>规则（设计 §3）：retest → learning；solved / solvedAdv 清零；
     * <b>failStreak 保持不变</b>；日志 reason=retest_fail，关联提交 id。</p>
     *
     * @return true=已处理；false=该格当前不是 retest（回调安全跳过）
     */
    public boolean retestFailFromJudge(Long studentId, Long kpId, Long submissionId) {
        planLockMapper.lockStudent(PlanLockMapper.PLAN_LOCK_KEY, studentId);
        StudentKp locked = studentKpMapper.lockOne(studentId, kpId);
        if (locked == null || !KpState.RETEST.equals(locked.getState())) {
            return false;
        }
        return applyRetestFail(locked, null, submissionId, "评测回调：复测未通过");
    }

    private boolean applyRetestFail(StudentKp locked, Long operatorId, Long submissionId, String note) {
        locked.setSolved(0);
        locked.setSolvedAdv(0);
        // failStreak 刻意不动（设计 §3 明确：复测失败连续没做出计数不变）
        return changeState(locked, KpState.LEARNING, LogReason.RETEST_FAIL, operatorId, submissionId, note);
    }

    // ================================================================
    // 查询（单生单点详情 / 单生全部状态）
    // ================================================================

    /** 单生单点详情：状态（无行合成 unlearned）+ 日志分页 + 计数。 */
    public StudentKpDetailVO detail(Long studentId, Long kpId, int page, int size) {
        PermissionService.requireAny(PermKeys.PLAN_BOARD_VIEW, PermKeys.PLAN_STATE_MANAGE);
        User user = userMapper.selectById(studentId);
        if (user == null) {
            throw new IllegalArgumentException("学生不存在：" + studentId);
        }
        Kp kp = kpMapper.selectById(kpId);
        if (kp == null || Boolean.TRUE.equals(kp.getDeleted())) {
            throw new IllegalArgumentException("知识点不存在或已删除：" + kpId);
        }
        int p = Math.max(1, page);
        int s = size <= 0 ? 20 : Math.min(size, 100);

        StudentKp row = studentKpMapper.findOne(studentId, kpId);
        StudentKpStateVO state = row == null
                ? StudentKpStateVO.ofMissing(studentId, kpId) : StudentKpStateVO.of(row);

        long total = logMapper.countByStudentKp(studentId, kpId);
        List<StudentKpLogVO> logs = logMapper.pageByStudentKp(studentId, kpId, s, (p - 1) * s)
                .stream().map(StudentKpLogVO::of).toList();

        StudentKpDetailVO vo = new StudentKpDetailVO();
        vo.setStudentId(studentId);
        vo.setUsername(user.getUsername());
        vo.setRealname(user.getRealname());
        vo.setKpId(kpId);
        vo.setKpName(kp.getName());
        vo.setState(state);
        vo.setLogs(logs);
        vo.setLogTotal(total);
        vo.setPage(p);
        vo.setSize(s);
        return vo;
    }

    /** 单生全部状态行（只有实际建行的格子；无行=未学由前端按全量 kp 补）。 */
    public List<StudentKpStateVO> listStates(Long studentId) {
        PermissionService.requireAny(PermKeys.PLAN_BOARD_VIEW, PermKeys.PLAN_STATE_MANAGE);
        User user = userMapper.selectById(studentId);
        if (user == null) {
            throw new IllegalArgumentException("学生不存在：" + studentId);
        }
        return studentKpMapper.listByStudent(studentId).stream()
                .map(StudentKpStateVO::of).toList();
    }

    // ================================================================
    // 校验工具
    // ================================================================

    private void requireStudentsExist(Set<Long> studentIds) {
        if (studentIds.isEmpty()) {
            throw new IllegalArgumentException("studentIds 不能为空");
        }
        List<User> found = userMapper.selectBatchIds(studentIds);
        if (found.size() != studentIds.size()) {
            Set<Long> got = new HashSet<>();
            for (User u : found) {
                got.add(u.getId());
            }
            for (Long id : studentIds) {
                if (!got.contains(id)) {
                    throw new IllegalArgumentException("学生不存在：" + id);
                }
            }
        }
    }

    private void requireKpsExist(Set<Long> kpIds) {
        if (kpIds.isEmpty()) {
            throw new IllegalArgumentException("kpIds 不能为空");
        }
        for (Long id : kpIds) {
            Kp kp = kpMapper.selectById(id);
            if (kp == null || Boolean.TRUE.equals(kp.getDeleted())) {
                throw new IllegalArgumentException("知识点不存在或已删除：" + id);
            }
        }
    }
}
