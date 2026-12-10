package com.ojtime.web.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.plan.dto.MyMapKpVO;
import com.ojtime.web.plan.dto.PlanTaskItemRow;
import com.ojtime.web.plan.dto.PlanTodayVO;
import com.ojtime.web.plan.entity.Kp;
import com.ojtime.web.plan.entity.KpPrereq;
import com.ojtime.web.plan.entity.ProblemKp;
import com.ojtime.web.plan.entity.StudentKp;
import com.ojtime.web.plan.entity.TaskGroup;
import com.ojtime.web.plan.entity.TaskItem;
import com.ojtime.web.plan.enums.KpLevel;
import com.ojtime.web.plan.enums.KpState;
import com.ojtime.web.plan.enums.TaskItemStatus;
import com.ojtime.web.plan.mapper.KpMapper;
import com.ojtime.web.plan.mapper.KpPrereqMapper;
import com.ojtime.web.plan.mapper.PlanLockMapper;
import com.ojtime.web.plan.mapper.PlanPickMapper;
import com.ojtime.web.plan.mapper.PlanRecordMapper;
import com.ojtime.web.plan.mapper.ProblemGapMapper;
import com.ojtime.web.plan.mapper.ProblemKpMapper;
import com.ojtime.web.plan.mapper.StudentKpMapper;
import com.ojtime.web.plan.mapper.TaskGroupMapper;
import com.ojtime.web.plan.mapper.TaskItemMapper;
import com.ojtime.web.plan.setting.PlanSettings;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 推题引擎 / 学生端任务组服务（方案 §3.2、§4.2）。
 *
 * <p>并发：入口先取学生级事务咨询锁（{@link PlanLockMapper}），任务组唯一性再由
 * 部分唯一索引 uq_task_group_open 兜底；插入冲突 catch {@link DuplicateKeyException}
 * 后重查，绝不向学生端冒 500。</p>
 *
 * <p>选题算法严格按 §4.2：到期复测（先 adv 后 basic，上限 retest-max）→
 * learning 点（max-active，solved=0 给 basic 否则 adv，缺档换档兜底）→
 * 填空轮转 + mastered 点 adv 练习；候选必须 deleted=false AND is_public=true、
 * 从未 AC、近 7 天 task_item 去重；选不到题注册 problem_gap 并跳过；
 * 空组返回 empty=true 且不落任何脏数据。</p>
 */
@Service
public class PlanTaskService {

    /** 空组原因（前端文案映射用）。 */
    public static final String EMPTY_REASON_NO_TASK = "no_task";

    private final PlanLockMapper planLockMapper;
    private final TaskGroupMapper taskGroupMapper;
    private final TaskItemMapper taskItemMapper;
    private final ProblemGapMapper problemGapMapper;
    private final PlanPickMapper planPickMapper;
    private final PlanRecordMapper planRecordMapper;
    private final StudentKpMapper studentKpMapper;
    private final KpMapper kpMapper;
    private final KpPrereqMapper kpPrereqMapper;
    private final ProblemKpMapper problemKpMapper;
    private final StudentKpStateService stateService;
    private final PlanSettings planSettings;

    public PlanTaskService(PlanLockMapper planLockMapper,
                           TaskGroupMapper taskGroupMapper,
                           TaskItemMapper taskItemMapper,
                           ProblemGapMapper problemGapMapper,
                           PlanPickMapper planPickMapper,
                           PlanRecordMapper planRecordMapper,
                           StudentKpMapper studentKpMapper,
                           KpMapper kpMapper,
                           KpPrereqMapper kpPrereqMapper,
                           ProblemKpMapper problemKpMapper,
                           StudentKpStateService stateService,
                           PlanSettings planSettings) {
        this.planLockMapper = planLockMapper;
        this.taskGroupMapper = taskGroupMapper;
        this.taskItemMapper = taskItemMapper;
        this.problemGapMapper = problemGapMapper;
        this.planPickMapper = planPickMapper;
        this.planRecordMapper = planRecordMapper;
        this.studentKpMapper = studentKpMapper;
        this.kpMapper = kpMapper;
        this.kpPrereqMapper = kpPrereqMapper;
        this.problemKpMapper = problemKpMapper;
        this.stateService = stateService;
        this.planSettings = planSettings;
    }

    // ================================================================
    // ① GET /api/plan/today
    // ================================================================

    /**
     * 今日任务组：有进行中组直接返回；无则持锁生成（空候选返回 empty=true）。
     */
    @Transactional
    public PlanTodayVO today(Long studentId) {
        planLockMapper.lockStudent(PlanLockMapper.PLAN_LOCK_KEY, studentId);
        TaskGroup open = taskGroupMapper.findOpen(studentId);
        if (open == null) {
            open = generateGroup(studentId);
        }
        return buildToday(studentId, open);
    }

    // ================================================================
    // ② POST /api/plan/items/{itemId}/give-up
    // ================================================================

    /**
     * 放弃任务项（方案 §3.2②）。
     * 强校验：item 属本人当前未完成组、status=todo、该生该 problem 至少 1 条 record（含 CE）。
     * 条件 UPDATE 幂等；复测项放弃走 retestFail 同口径；组内全终态则收尾组。
     */
    @Transactional
    public PlanTodayVO giveUp(Long studentId, Long itemId) {
        planLockMapper.lockStudent(PlanLockMapper.PLAN_LOCK_KEY, studentId);
        TaskItem item = taskItemMapper.findOpenItemForStudent(itemId, studentId);
        if (item == null) {
            throw new IllegalArgumentException("任务项不存在或不属于当前进行中的任务组");
        }
        if (!TaskItemStatus.TODO.equals(item.getStatus())) {
            throw new IllegalArgumentException("当前任务项状态为 " + item.getStatus() + "，不能放弃");
        }
        if (!planRecordMapper.existsAnyRecord(studentId, item.getProblemId())) {
            throw new IllegalArgumentException("还没有提交记录，不能放弃（至少提交一次后才可放弃）");
        }
        int affected = taskItemMapper.markGivenUpIfTodo(itemId);
        if (affected == 0) {
            // 并发下已被判题回调/其它请求终态化
            throw new IllegalArgumentException("任务项状态已变化，放弃未生效");
        }
        if (Boolean.TRUE.equals(item.getIsRetest())) {
            // 复测项放弃 = 复测失败：回 learning、solved/solved_adv 清零、fail_streak 不变
            stateService.retestFailFromJudge(studentId, item.getKpId(), null);
        } else {
            // 普通项放弃 = 没做出：fail_streak +1（方案 §4.1：放弃在 give-up 接口 +1）
            StudentKp skp = studentKpMapper.lockOne(studentId, item.getKpId());
            if (skp != null) {
                skp.setFailStreak((skp.getFailStreak() == null ? 0 : skp.getFailStreak()) + 1);
                studentKpMapper.updateById(skp);
            }
        }
        taskGroupMapper.finishIfAllDone(item.getGroupId());

        TaskGroup open = taskGroupMapper.findOpen(studentId);
        return buildToday(studentId, open);
    }

    // ================================================================
    // ③ GET /api/plan/my-map
    // ================================================================

    /** 我的知识点地图：按 sort_order 返回本人全部 kp 状态与四态中文提示（只含本人数据）。 */
    public List<MyMapKpVO> myMap(Long studentId) {
        List<Kp> kps = kpMapper.selectList(new LambdaQueryWrapper<Kp>()
                .eq(Kp::getDeleted, false)
                .orderByAsc(Kp::getSortOrder).orderByAsc(Kp::getId));
        Map<Long, StudentKp> stateMap = new HashMap<>();
        for (StudentKp sk : studentKpMapper.listByStudent(studentId)) {
            stateMap.put(sk.getKpId(), sk);
        }
        Map<Long, List<Long>> prereqOf = new HashMap<>();
        Map<Long, String> kpNames = new HashMap<>();
        for (Kp k : kps) {
            kpNames.put(k.getId(), k.getName());
        }
        for (KpPrereq edge : kpPrereqMapper.selectList(null)) {
            if (kpNames.containsKey(edge.getKpId()) && kpNames.containsKey(edge.getPrereqKpId())) {
                prereqOf.computeIfAbsent(edge.getKpId(), k -> new ArrayList<>()).add(edge.getPrereqKpId());
            }
        }

        int solvedRequired = planSettings.retestSolvedRequired();
        int advRequired = planSettings.retestAdvRequired();
        OffsetDateTime now = OffsetDateTime.now();

        List<MyMapKpVO> result = new ArrayList<>(kps.size());
        for (Kp kp : kps) {
            MyMapKpVO vo = new MyMapKpVO();
            vo.setKpId(kp.getId());
            vo.setName(kp.getName());
            vo.setSortOrder(kp.getSortOrder());
            StudentKp sk = stateMap.get(kp.getId());
            if (sk == null) {
                vo.setState(KpState.UNLEARNED);
                vo.setSolved(0);
                vo.setSolvedAdv(0);
            } else {
                vo.setState(sk.getState());
                vo.setStateSince(sk.getStateSince());
                vo.setSolved(sk.getSolved());
                vo.setSolvedAdv(sk.getSolvedAdv());
                vo.setRetestDueAt(sk.getRetestDueAt());
            }
            vo.setHintText(buildHintText(studentId, kp, sk, vo.getState(),
                    solvedRequired, advRequired, prereqOf, kpNames, now));
            result.add(vo);
        }
        return result;
    }

    /** §3.2③ 四态中文提示规则。 */
    private String buildHintText(Long studentId, Kp kp, StudentKp sk, String state,
                                 int solvedRequired, int advRequired,
                                 Map<Long, List<Long>> prereqOf, Map<Long, String> kpNames,
                                 OffsetDateTime now) {
        switch (state) {
            case KpState.MASTERED:
                return "已掌握";
            case KpState.LEARNING: {
                int solved = sk == null ? 0 : sk.getSolved();
                int solvedAdv = sk == null ? 0 : sk.getSolvedAdv();
                int n = Math.max(0, solvedRequired - solved);
                int m = Math.max(0, advRequired - solvedAdv);
                return "再自己做出 " + n + " 道题（含 " + m + " 道提高题）";
            }
            case KpState.RETEST: {
                OffsetDateTime due = sk == null ? null : sk.getRetestDueAt();
                if (due == null || !due.isAfter(now)) {
                    return "复测题已就绪，请完成今日任务";
                }
                long days = Math.max(1L, (long) Math.ceil(Duration.between(now, due).toSeconds() / 86400.0));
                return "等待复测，" + days + " 天后可做复测题";
            }
            case KpState.UNLEARNED:
            default: {
                List<String> unmet = new ArrayList<>();
                for (Long preId : prereqOf.getOrDefault(kp.getId(), List.of())) {
                    String preState = stateService.effectiveState(studentId, preId);
                    if (!KpState.MASTERED.equals(preState) && !KpState.RETEST.equals(preState)) {
                        unmet.add(kpNames.getOrDefault(preId, String.valueOf(preId)));
                    }
                }
                if (unmet.isEmpty()) {
                    return "即将开放";
                }
                return "先掌握前置：" + String.join("、", unmet);
            }
        }
    }

    // ================================================================
    // 任务组生成（方案 §4.2）
    // ================================================================

    /** 一次选题的中间结构。 */
    private record Picked(Long problemId, Long kpId, boolean retest) {
    }

    /**
     * 持锁生成新任务组。
     *
     * @return 新建的进行中组；无任何可推题时返回 null（empty=true，不落脏数据）
     */
    private TaskGroup generateGroup(Long studentId) {
        int size = Math.max(1, planSettings.groupSize());
        int retestMax = Math.max(0, planSettings.groupRetestMax());
        int maxActive = Math.max(0, planSettings.learningMaxActive());

        List<Picked> picked = new ArrayList<>();
        List<Long> usedProblemIds = new ArrayList<>();

        // ---- 第 1 步：到期复测（到期早的优先，先 adv 后 basic）----
        List<StudentKp> dueRetests = studentKpMapper.selectList(new LambdaQueryWrapper<StudentKp>()
                .eq(StudentKp::getStudentId, studentId)
                .eq(StudentKp::getState, KpState.RETEST)
                .isNotNull(StudentKp::getRetestDueAt)
                .le(StudentKp::getRetestDueAt, OffsetDateTime.now())
                .orderByAsc(StudentKp::getRetestDueAt)
                .last("LIMIT " + retestMax));
        for (StudentKp skp : dueRetests) {
            Long p = pickWithFallback(studentId, skp.getKpId(), KpLevel.ADV, usedProblemIds);
            if (p == null) {
                // 复测无题：登记缺题并跳过（暂停，不改 retest_due_at）
                registerGap(skp.getKpId(), KpLevel.ADV);
                continue;
            }
            picked.add(new Picked(p, skp.getKpId(), true));
            usedProblemIds.add(p);
        }

        // ---- 第 2 步：学习中知识点（进入 learning 最早的 max-active 个，每点 1 道）----
        List<StudentKp> actives = studentKpMapper.selectList(new LambdaQueryWrapper<StudentKp>()
                .eq(StudentKp::getStudentId, studentId)
                .eq(StudentKp::getState, KpState.LEARNING)
                .orderByAsc(StudentKp::getStateSince)
                .last("LIMIT " + maxActive));
        for (StudentKp skp : actives) {
            if (picked.size() >= size) {
                break;
            }
            String preferred = (skp.getSolved() != null && skp.getSolved() == 0)
                    ? KpLevel.BASIC : KpLevel.ADV;
            Long p = pickWithFallback(studentId, skp.getKpId(), preferred, usedProblemIds);
            if (p == null) {
                registerGap(skp.getKpId(), preferred);
                continue;
            }
            picked.add(new Picked(p, skp.getKpId(), false));
            usedProblemIds.add(p);
        }

        // ---- 第 3 步：填空 ----
        // 3a：继续给 active 点轮转加题（规则同第 2 步），一整轮无进展才停
        boolean progressed = true;
        while (picked.size() < size && progressed && !actives.isEmpty()) {
            progressed = false;
            for (StudentKp skp : actives) {
                if (picked.size() >= size) {
                    break;
                }
                String preferred = (skp.getSolved() != null && skp.getSolved() == 0)
                        ? KpLevel.BASIC : KpLevel.ADV;
                Long p = pickWithFallback(studentId, skp.getKpId(), preferred, usedProblemIds);
                if (p != null) {
                    picked.add(new Picked(p, skp.getKpId(), false));
                    usedProblemIds.add(p);
                    progressed = true;
                }
            }
        }
        // 3b：掌握点的提高练习（不改变状态）
        while (picked.size() < size) {
            Long p = planPickMapper.pickMasteredAdv(studentId, safeExclude(usedProblemIds));
            if (p == null) {
                break;
            }
            ProblemKp label = problemKpMapper.selectOne(new LambdaQueryWrapper<ProblemKp>()
                    .eq(ProblemKp::getProblemId, p));
            // pickMasteredAdv 内 JOIN problem_kp，理论上 label 必存在；防御性跳过
            if (label == null) {
                break;
            }
            picked.add(new Picked(p, label.getKpId(), false));
            usedProblemIds.add(p);
        }

        // 空组：不落任何脏数据，直接返回 empty
        if (picked.isEmpty()) {
            return null;
        }

        TaskGroup group = new TaskGroup();
        group.setStudentId(studentId);
        try {
            taskGroupMapper.insert(group);
        } catch (DuplicateKeyException e) {
            // 部分唯一索引兜底（理论极端并发）：重查已有 open 组，不冒 500
            TaskGroup existing = taskGroupMapper.findOpen(studentId);
            if (existing != null) {
                return existing;
            }
            throw e;
        }
        for (Picked pick : picked) {
            TaskItem item = new TaskItem();
            item.setGroupId(group.getId());
            item.setProblemId(pick.problemId());
            item.setKpId(pick.kpId());
            item.setIsRetest(pick.retest());
            item.setStatus(TaskItemStatus.TODO);
            taskItemMapper.insert(item);
        }
        return group;
    }

    /**
     * 按首选档位随机选题；选不到则换另一档位兜底（§4.2）。
     * 两档都空时返回 null（调用方负责 registerGap）。
     */
    private Long pickWithFallback(Long studentId, Long kpId, String preferredLevel,
                                  List<Long> usedProblemIds) {
        Long p = planPickMapper.pickCandidate(studentId, kpId, preferredLevel,
                safeExclude(usedProblemIds));
        if (p != null) {
            return p;
        }
        String other = KpLevel.ADV.equals(preferredLevel) ? KpLevel.BASIC : KpLevel.ADV;
        return planPickMapper.pickCandidate(studentId, kpId, other, safeExclude(usedProblemIds));
    }

    /** 缺题登记：open 行 upsert 后按 distinct 在学学生重算 student_count（不做简单 +1）。 */
    private void registerGap(Long kpId, String level) {
        problemGapMapper.insertOpenIgnore(kpId, level);
        problemGapMapper.recomputeStudentCount(kpId, level);
    }

    /** IN 列表永不为空（SQL 合法性），空时给不可能命中的 -1。 */
    private List<Long> safeExclude(List<Long> usedProblemIds) {
        return usedProblemIds.isEmpty() ? List.of(-1L) : usedProblemIds;
    }

    // ================================================================
    // 响应装配
    // ================================================================

    private PlanTodayVO buildToday(Long studentId, TaskGroup group) {
        PlanTodayVO vo = new PlanTodayVO();
        vo.setCompletedGroupsToday(taskGroupMapper.countFinishedToday(studentId));
        if (group == null) {
            vo.setEmpty(true);
            vo.setEmptyReason(EMPTY_REASON_NO_TASK);
            vo.setItems(List.of());
            return vo;
        }
        PlanTodayVO.GroupBrief brief = new PlanTodayVO.GroupBrief();
        brief.setId(group.getId());
        brief.setCreatedAt(group.getCreatedAt());
        brief.setFinishedAt(group.getFinishedAt());
        vo.setGroup(brief);

        List<PlanTaskItemRow> rows = taskItemMapper.listRowsByGroup(group.getId(), studentId);
        List<PlanTodayVO.Item> items = new ArrayList<>(rows.size());
        for (PlanTaskItemRow row : rows) {
            PlanTodayVO.Item item = new PlanTodayVO.Item();
            item.setItemId(row.getItemId());
            item.setProblemId(row.getProblemId());
            item.setPid(row.getPid());
            item.setTitle(row.getTitle());
            item.setKpId(row.getKpId());
            item.setLevel(row.getLevel());
            item.setIsRetest(row.getIsRetest());
            item.setStatus(row.getStatus());
            item.setSubmitted(row.getSubmitted());
            item.setAc(TaskItemStatus.AC.equals(row.getStatus()));
            items.add(item);
        }
        vo.setItems(items);
        vo.setEmpty(false);
        return vo;
    }
}
