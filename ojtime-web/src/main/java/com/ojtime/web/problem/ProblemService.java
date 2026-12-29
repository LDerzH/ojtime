package com.ojtime.web.problem;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.judge.ObjectiveSupport;
import com.ojtime.web.problem.dto.ProblemCreateRequest;
import com.ojtime.web.problem.dto.ProblemListItemVO;
import com.ojtime.web.problem.dto.ProblemPageVO;
import com.ojtime.web.problem.dto.ProblemUpdateRequest;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.problem.mapper.ProblemTagRefMapper;
import com.ojtime.web.taglib.entity.Tag;
import com.ojtime.web.taglib.mapper.TagMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.SubmitStatusSupport;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.antiai.service.AntiAiService;
import com.ojtime.web.contest.OiContestGuard;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.entity.ContestClazz;
import com.ojtime.web.contest.entity.ContestParticipant;
import com.ojtime.web.contest.entity.ContestProblem;
import com.ojtime.web.contest.mapper.ContestClazzMapper;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.contest.mapper.ContestParticipantMapper;
import com.ojtime.web.contest.mapper.ContestProblemMapper;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 题目服务：分页列表、CRUD、标签设置、题面查询。
 *
 * <p>权限规则（阶段4）：</p>
 * <ul>
 *   <li>列表/详情：公开可读，但非教师/管理员只看 {@code is_public=true} 的题。</li>
 *   <li>创建：仅教师/管理员（controller 层拦截，service 内再校验）。</li>
 *   <li>更新/删除/设标签/传数据：管理员可操作任意题；教师仅能操作自己创建的题（owner_id == 当前用户）。</li>
 *   <li>删除为软删除（deleted=true），不物理删。</li>
 * </ul>
 */
@Service
public class ProblemService {

    private final ProblemMapper problemMapper;
    private final TagMapper tagMapper;
    private final ProblemTagRefMapper tagRefMapper;
    private final ObjectiveSupport objectiveSupport;
    private final RecordMapper recordMapper;
    private final UserMapper userMapper;
    private final RealnameMasker realnameMasker;
    private final ProblemDataStorageService problemDataStorage;
    /** 以下四个用于「非公开题但属于我参赛的比赛」的可见性判定 */
    private final ContestProblemMapper contestProblemMapper;
    private final ContestMapper contestMapper;
    private final ContestParticipantMapper contestParticipantMapper;
    private final ContestClazzMapper contestClazzMapper;
    private final ClazzMemberMapper clazzMemberMapper;
    private final AntiAiService antiAiService;
    /** OI 赛中盲测判定（服务端自主，不信任前端传参） */
    private final OiContestGuard oiContestGuard;
    private final CampusScope campusScope;

    public ProblemService(ProblemMapper problemMapper,
                          TagMapper tagMapper,
                          ProblemTagRefMapper tagRefMapper,
                          ObjectiveSupport objectiveSupport,
                          RecordMapper recordMapper,
                          UserMapper userMapper,
                          RealnameMasker realnameMasker,
                          ProblemDataStorageService problemDataStorage,
                          ContestProblemMapper contestProblemMapper,
                          ContestMapper contestMapper,
                          ContestParticipantMapper contestParticipantMapper,
                          ContestClazzMapper contestClazzMapper,
                          ClazzMemberMapper clazzMemberMapper,
                          AntiAiService antiAiService,
                          OiContestGuard oiContestGuard,
                          CampusScope campusScope) {
        this.problemMapper = problemMapper;
        this.tagMapper = tagMapper;
        this.tagRefMapper = tagRefMapper;
        this.objectiveSupport = objectiveSupport;
        this.recordMapper = recordMapper;
        this.userMapper = userMapper;
        this.realnameMasker = realnameMasker;
        this.problemDataStorage = problemDataStorage;
        this.contestProblemMapper = contestProblemMapper;
        this.contestMapper = contestMapper;
        this.contestParticipantMapper = contestParticipantMapper;
        this.contestClazzMapper = contestClazzMapper;
        this.clazzMemberMapper = clazzMemberMapper;
        this.antiAiService = antiAiService;
        this.oiContestGuard = oiContestGuard;
        this.campusScope = campusScope;
    }

    // ------------------------------------------------------------------
    // 列表
    // ------------------------------------------------------------------

    /**
     * 分页列表：keyword（标题/pid 模糊）、difficulties（多选，OR）、tagIds、tagMatch、isPublic、sort 筛选/排序。
     *
     * @param difficulties 难度列表（可多个，任意命中）
     * @param tagIds       标签 id 列表（可多个）
     * @param tagMatch     OR=任一命中（默认）；AND=全部命中
     * @param sort         排序：default/空=按题号（pid）升序；latest=按上传时间倒序
     */
    public ProblemPageVO list(long page, long size, String keyword, List<Integer> difficulties,
                              List<Long> tagIds, String tagMatch, Boolean isPublic, String sort, boolean dataIssues) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<Problem> qw = new LambdaQueryWrapper<>();
        qw.eq(Problem::getDeleted, false);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            qw.and(w -> w.apply("lower(title) LIKE lower({0})", "%" + kw + "%")
                    .or().apply("lower(pid) LIKE lower({0})", "%" + kw + "%"));
        }
        if (difficulties != null && !difficulties.isEmpty()) {
            List<Integer> clean = difficulties.stream().filter(java.util.Objects::nonNull).distinct().toList();
            if (!clean.isEmpty()) {
                qw.in(Problem::getDifficulty, clean);
            }
        }
        if (isPublic != null) {
            qw.eq(Problem::getIsPublic, isPublic);
        }
        // 非教师/管理员只看公开题
        CurrentUser cu = AuthUtils.currentUser();
        boolean privileged = PermissionService.viewStaff(cu, PermKeys.PROBLEM_VIEW_STAFF);
        if (!privileged) {
            if (PermissionService.hasAny(cu, PermKeys.PROBLEM_CONTRIBUTE_CAMPUS, PermKeys.PROBLEM_DATA_CAMPUS)) {
                Long ownCampus = campusScope.requireOwnCampusId(cu);
                qw.and(w -> w.eq(Problem::getIsPublic, true).or(draft ->
                        draft.eq(Problem::getOwnerId, cu.id()).eq(Problem::getCampusId, ownCampus)));
            } else {
                qw.eq(Problem::getIsPublic, true);
            }
            // 阶段181：比赛期间隐藏题目——排除「正进行中且 hide_problems=true」的比赛所挂题目。
            // 仅影响题库列表/搜索；题目详情不受影响（比赛页仍可进入题面）。
            qw.notInSql(Problem::getId,
                    "SELECT cp.problem_id FROM contest_problem cp JOIN contest c ON c.id = cp.contest_id "
                    + "WHERE c.hide_problems = true AND c.deleted = false "
                    + "AND c.begin_at IS NOT NULL AND c.end_at IS NOT NULL "
                    + "AND now() >= c.begin_at AND now() <= c.end_at");
        }

        if (tagIds != null && !tagIds.isEmpty()) {
            List<Long> clean = tagIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
            if (!clean.isEmpty()) {
                // 「整体替换」后题目只挂叶子标签；选中父标签时应命中其后代叶子 → 先做后代展开。
                boolean all = "AND".equalsIgnoreCase(tagMatch);
                List<Long> ids;
                if (all) {
                    // AND：每个选中标签各展开为「自身+后代」，取交集（题目需命中每个标签各自的后代集合）
                    List<Long> acc = null;
                    for (Long tid : clean) {
                        List<Long> hit = problemMapper.selectProblemIdsByAnyTag(
                                tagMapper.expandToDescendants(List.of(tid)));
                        if (acc == null) {
                            acc = new ArrayList<>(hit);
                        } else {
                            java.util.Set<Long> hs = new java.util.HashSet<>(hit);
                            acc.removeIf(x -> !hs.contains(x));
                        }
                        if (acc.isEmpty()) {
                            break;
                        }
                    }
                    ids = acc == null ? List.of() : acc;
                } else {
                    ids = problemMapper.selectProblemIdsByAnyTag(tagMapper.expandToDescendants(clean));
                }
                if (ids.isEmpty()) {
                    return ProblemSupport.emptyPage(p, s);
                }
                qw.in(Problem::getId, ids);
            }
        }

        Map<Long, String> issues = Map.of();
        if (dataIssues) {
            if (!privileged || !cu.hasPermission(PermKeys.PROBLEM_CREATE)) {
                throw new AccessDeniedException("无权检查题目测试数据");
            }
            issues = problemDataStorage.textDataIssues(null);
            var ids = issues.keySet();
            if (ids.isEmpty()) return ProblemSupport.emptyPage(p, s);
            qw.in(Problem::getId, ids);
        }

        if ("latest".equalsIgnoreCase(sort)) {
            // 最新题目：按创建时间倒序（同时间按 id 倒序兜底，保证分页稳定）
            qw.orderByDesc(Problem::getCreatedAt).orderByDesc(Problem::getId);
        } else {
            // 默认排序：按题号（pid）升序
            qw.orderByAsc(Problem::getPid);
        }
        Page<Problem> result = problemMapper.selectPage(new Page<>(p, s), qw);

        ProblemPageVO vo = new ProblemPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        List<Problem> records = result.getRecords();
        Map<Long, List<String>> tagMap = loadTagNameMap(records.stream().map(Problem::getId).toList());
        // 批量取题目统计（通过人数 / 总尝试），未出现的题目补 0
        List<Long> ids = records.stream().map(Problem::getId).toList();
        if (!dataIssues && privileged) issues = problemDataStorage.textDataIssues(ids);
        Map<Long, RecordMapper.ProblemStat> statMap = new HashMap<>();
        if (!ids.isEmpty()) {
            for (RecordMapper.ProblemStat st : recordMapper.selectProblemStats(ids)) {
                statMap.put(st.getProblemId(), st);
            }
        }
        // 当前用户逐题提交状态（AC / 最高分）：一次 group by，无 N+1
        Map<Long, String> myStatusMap = new HashMap<>();
        if (!ids.isEmpty() && cu != null) {
            for (RecordMapper.UserProblemStatus us : recordMapper.selectUserProblemStatuses(cu.id(), ids)) {
                myStatusMap.put(us.getProblemId(),
                        com.ojtime.web.record.SubmitStatusSupport.format(us.getAc(), us.getMaxScore()));
            }
        }
        // 上传者用户名（题目 owner）
        Map<Long, String> ownerNameMap = loadOwnerNameMap(records);
        Map<Long, User> ownerUserMap = loadOwnerUserMap(records);
        for (Problem pr : records) {
            ProblemListItemVO item = new ProblemListItemVO();
            item.setId(pr.getId());
            item.setDataIssue(issues.get(pr.getId()));
            item.setPid(pr.getPid());
            item.setTitle(pr.getTitle());
            item.setDifficulty(pr.getDifficulty());
            item.setTimeMs(pr.getTimeMs());
            item.setMemoryKb(pr.getMemoryKb());
            item.setType(pr.getType());
            item.setTotalScore(pr.getTotalScore() == null ? 100 : pr.getTotalScore());
            item.setIsPublic(pr.getIsPublic());
            item.setUpdatedAt(pr.getUpdatedAt());
            item.setTags(tagMap.getOrDefault(pr.getId(), Collections.emptyList()));
            RecordMapper.ProblemStat st = statMap.get(pr.getId());
            item.setAcCount(st == null || st.getAcUsers() == null ? 0L : st.getAcUsers());
            item.setSubmitCount(st == null || st.getAttempts() == null ? 0L : st.getAttempts());
            item.setOwnerName(ownerNameMap.get(pr.getOwnerId()));
            if (pr.getOwnerId() != null) {
                User owner = ownerUserMap.get(pr.getOwnerId());
                if (owner != null) {
                    item.setOwnerRealname(realnameMasker.mask(owner.getRealname(), owner.getId()));
                }
            }
            item.setOwnerId(pr.getOwnerId());
            item.setCampusId(pr.getCampusId());
            item.setMyStatus(myStatusMap.get(pr.getId()));
            vo.getItems().add(item);
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 详情
    // ------------------------------------------------------------------

    /** 按展示编号 pid 查询题面（非教师/管理员仅可见公开题）。 */
    public ProblemVO getProblem(String pid) {
        return getProblem(pid, null);
    }

    /**
     * 按展示编号 pid 查询题面；附带比赛上下文。
     *
     * <p>盲测保护（<b>服务端自主判定，不信任前端传参</b>）：
     * 只要当前用户正处于一场「OI 赛制且未结束」的比赛中，且该题在比赛的题目列表内，
     * 就进入盲测——不回填 {@code myStatus}（不显示 AC/分数）、不下发题目标签。
     * 即使前端删除/篡改 URL 上的 contestId 也绕不过去。</p>
     */
    public ProblemVO getProblem(String pid, Long contestId) {
        Problem problem = problemMapper.selectOne(new LambdaQueryWrapper<Problem>()
                .eq(Problem::getPid, pid)
                .eq(Problem::getDeleted, false));
        if (problem == null) {
            throw new ResourceNotFoundException("题目不存在: " + pid);
        }
        if (!canView(problem)) {
            throw new ResourceNotFoundException("题目不存在: " + pid);
        }
        ProblemVO vo = toVO(problem);
        if (isProblemInRunningOiContest(problem.getId(), contestId)) {
            vo.setMyStatus(null);
            // 盲测：隐藏题目标签（标签会暴露考点，如「动态规划」「线段树」）
            vo.getTags().clear();
            // 告诉前端进入盲测：隐藏状态标签、锁题解/讨论、提交后不提示结果
            vo.setBlind(true);
        }
        return vo;
    }

    /**
     * 该题目是否处于「当前用户正在参加的 OI 比赛」的盲测窗口。
     *
     * <p>判定顺序（<b>任一命中即盲测</b>）：</p>
     * <ol>
     *   <li>服务端自查：当前用户正在进行中的 OI 比赛里含有该题 → 盲测；</li>
     *   <li>回退兼容：前端传来的 {@code contestId} 对应 OI 且未结束 → 盲测。</li>
     * </ol>
     *
     * <p>关键在于第 1 条：不依赖前端传参，学生删除 URL 上的 contestId 仍会被拦截。</p>
     */
    public boolean isProblemInRunningOiContest(Long problemId, Long contestId) {
        // ---- 1) 服务端自主判定（不依赖前端传参） ----
        if (oiContestGuard.isBlindForProblem(problemId)) {
            return true;
        }
        // ---- 2) 回退兼容前端传参 ----
        return isBlindContest(contestId);
    }

    /**
     * 是否处于「OI 赛制且未结束」的盲测窗口。
     *
     * <p>比赛不存在 / 非 OI / 已结束 → 不盲测（false）。
     * 时间判定优先用 endAt；无 endAt 视为未结束。</p>
     */
    private boolean isBlindContest(Long contestId) {
        if (contestId == null) {
            return false;
        }
        Contest c = contestMapper.selectById(contestId);
        if (c == null || Boolean.TRUE.equals(c.getDeleted())) {
            return false;
        }
        if (!"OI".equals(c.getRule())) {
            return false;
        }
        java.time.OffsetDateTime now = java.time.OffsetDateTime.now();
        return c.getEndAt() == null || now.isBefore(c.getEndAt());
    }

    // ------------------------------------------------------------------
    // 写操作
    // ------------------------------------------------------------------

    /** 创建题目（教师/管理员）。 */
    @Audit(action = "problem.create", targetType = "problem")
    @Transactional
    public ProblemVO create(ProblemCreateRequest req) {
        CurrentUser cu = PermissionService.requireAny(PermKeys.PROBLEM_CREATE, PermKeys.PROBLEM_CONTRIBUTE_CAMPUS);

        String pid = ProblemSupport.trim(req.getPid());
        String title = ProblemSupport.trim(req.getTitle());
        if (pid.isEmpty()) {
            throw new IllegalArgumentException("pid 不能为空");
        }
        if (title.isEmpty()) {
            throw new IllegalArgumentException("title 不能为空");
        }
        ContentLimitService.check(LimitSettings.PROBLEM_TITLE, title);
        if (req.getTimeMs() == null || req.getTimeMs() <= 0) {
            throw new IllegalArgumentException("timeMs 必须 > 0");
        }
        if (req.getMemoryKb() == null || req.getMemoryKb() <= 0) {
            throw new IllegalArgumentException("memoryKb 必须 > 0");
        }
        Integer difficulty = ProblemSupport.normalizeDifficulty(req.getDifficulty());
        String type = ProblemSupport.normalizeType(req.getType());
        String content = (!"objective".equals(type) && !"answer".equals(type))
                ? ProblemSampleNormalizer.normalize(req.getContent())
                : req.getContent();
        ContentLimitService.check(LimitSettings.PROBLEM_CONTENT, content);

        if (pidExists(pid)) {
            throw new IllegalArgumentException("pid 已存在: " + pid);
        }

        Problem problem = new Problem();
        problem.setPid(pid);
        problem.setTitle(title);
        problem.setDifficulty(difficulty);
        problem.setTimeMs(req.getTimeMs());
        problem.setMemoryKb(req.getMemoryKb());
        problem.setType(type);
        problem.setTotalScore(normalizeTotalScore(req.getTotalScore()));
        problem.setContent(content);
        if ("objective".equals(type)) {
            String objAns = ProblemSupport.trim(req.getObjectiveAnswers());
            if (objAns.isEmpty()) {
                throw new IllegalArgumentException("客观题必须提供 objectiveAnswers 标准答案");
            }
            objectiveSupport.parseStdAnswers(objAns); // 校验 JSON 合法
            problem.setObjectiveAnswers(objAns);
        }
        problem.setOwnerId(cu.id());
        problem.setCampusId(campusScope.campusIdOf(cu));
        problem.setIsPublic(PermissionService.has(cu, PermKeys.PROBLEM_CREATE)
                && (req.getIsPublic() == null || req.getIsPublic()));
        problem.setDeleted(false);
        // 防AI蜜罐变量名
        problem.setAntiAiVar(ProblemSupport.trimToNull(req.getAntiAiVar()));
        problemMapper.insert(problem);

        return toVO(problem);
    }

    /** 更新题目（管理员任意；教师仅自己创建的题）。 */
    @Audit(action = "problem.update", targetType = "problem", idArg = 0)
    @Transactional
    public ProblemVO update(Long id, ProblemUpdateRequest req) {
        // 多校区 R7：入口闸门放宽为 own / campus / any 任一（只挂「校区题库维护」的老师没有 edit.own）
        CurrentUser cu = requireWriteIdentity();
        Problem problem = problemMapper.selectById(id);
        if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + id);
        }
        assertCanWrite(problem, cu);
        AuditContext.before(problem);

        if (req.getTitle() != null && !req.getTitle().isBlank()) {
            problem.setTitle(ProblemSupport.trim(req.getTitle()));
        }
        if (req.getDifficulty() != null) {
            problem.setDifficulty(ProblemSupport.normalizeDifficulty(req.getDifficulty()));
        }
        if (req.getTimeMs() != null) {
            if (req.getTimeMs() <= 0) {
                throw new IllegalArgumentException("timeMs 必须 > 0");
            }
            problem.setTimeMs(req.getTimeMs());
        }
        if (req.getMemoryKb() != null) {
            if (req.getMemoryKb() <= 0) {
                throw new IllegalArgumentException("memoryKb 必须 > 0");
            }
            problem.setMemoryKb(req.getMemoryKb());
        }
        if (req.getType() != null) {
            problem.setType(ProblemSupport.normalizeType(req.getType()));
        }
        if (req.getTotalScore() != null) {
            problem.setTotalScore(normalizeTotalScore(req.getTotalScore()));
        }
        if (req.getContent() != null) {
            String content = (!"objective".equals(problem.getType()) && !"answer".equals(problem.getType()))
                    ? ProblemSampleNormalizer.normalize(req.getContent())
                    : req.getContent();
            problem.setContent(content);
        }
        ContentLimitService.check(LimitSettings.PROBLEM_TITLE, problem.getTitle());
        ContentLimitService.check(LimitSettings.PROBLEM_CONTENT, problem.getContent());
        if (req.getObjectiveAnswers() != null) {
            String objAns = req.getObjectiveAnswers().trim();
            if (objAns.isEmpty()) {
                throw new IllegalArgumentException("客观题标准答案不能为空");
            }
            objectiveSupport.parseStdAnswers(objAns); // 校验 JSON 合法
            problem.setObjectiveAnswers(objAns);
        }
        if (req.getIsPublic() != null && !req.getIsPublic().equals(problem.getIsPublic())) {
            if (usesContributorAccess(cu)) {
                throw new AccessDeniedException("学生协作者不能修改题目的公开状态");
            }
            problem.setIsPublic(req.getIsPublic());
        }
        // 防AI蜜罐变量名：传了就更新（空字符串 = 清除，使用全局默认）
        if (req.getAntiAiVar() != null) {
            problem.setAntiAiVar(ProblemSupport.trimToNull(req.getAntiAiVar()));
        }
        // pid 变更（需重校验全局唯一）
        if (req.getPid() != null && !req.getPid().isBlank()) {
            String newPid = ProblemSupport.trim(req.getPid());
            if (!newPid.equals(problem.getPid()) && pidExists(newPid)) {
                throw new IllegalArgumentException("pid 已存在: " + newPid);
            }
            problem.setPid(newPid);
        }

        problem.setUpdatedAt(OffsetDateTime.now());
        // objective 题必须有标准答案（含把 type 从别的类型改成 objective 的情况）
        if ("objective".equals(problem.getType())
                && (problem.getObjectiveAnswers() == null || problem.getObjectiveAnswers().isBlank())) {
            throw new IllegalArgumentException("客观题必须提供 objectiveAnswers 标准答案");
        }
        problemMapper.updateById(problem);
        return toVO(problem);
    }

    /**
     * 软删除题目（deleted=true，不物理删）。
     *
     * <p>阶段33 起支持两种路径：</p>
     * <ul>
     *   <li>持有 {@link PermKeys#PROBLEM_DELETE}（原语义）→ 再经 {@link #assertCanWrite} 判定：
     *       有 {@code problem.edit.any} 者可删任意题，否则仅能删自己的题（需 {@code problem.edit.own}）。</li>
     *   <li>仅持有 {@link PermKeys#PROBLEM_DELETE_OWN}（新增）→ <b>仅能删自己创建的题</b>，
     *       无需 problem.delete/edit.own，方便「出题组」等自定义角色只拿删除自己的题的能力。</li>
     * </ul>
     */
    @Audit(action = "problem.delete", targetType = "problem", idArg = 0)
    @Transactional
    public void delete(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        boolean full = PermissionService.has(cu, PermKeys.PROBLEM_DELETE);
        boolean ownOnly = PermissionService.has(cu, PermKeys.PROBLEM_DELETE_OWN);
        // 先判权限（无任何删除权限直接 403，不泄露题目是否存在）
        if (!full && !ownOnly) {
            throw new AccessDeniedException("仅题目创建者或管理员可删除该题目");
        }
        Problem problem = problemMapper.selectById(id);
        if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + id);
        }
        if (full) {
            // 旧语义：删除权限 + owner 判定（有 edit.any 者可删任意题，否则仅自己的）
            assertCanWrite(problem, cu);
        } else if (problem.getOwnerId() == null || !problem.getOwnerId().equals(cu.id())) {
            // 新语义：仅有 problem.delete.own → 非自己的题一律 403
            throw new AccessDeniedException("仅题目创建者或管理员可删除该题目");
        }
        AuditContext.put("before", problem);
        problem.setDeleted(true);
        problem.setUpdatedAt(OffsetDateTime.now());
        problemMapper.updateById(problem);
    }

    /** 设置题目标签（按 tag id 全量覆盖）。 */
    @Audit(action = "problem.tags.set", targetType = "problem", idArg = 0)
    @Transactional
    public void setTags(Long id, List<Long> tagIds) {
        CurrentUser cu = PermissionService.require(PermKeys.PROBLEM_TAG, "仅教师或管理员可执行该操作");
        Problem problem = problemMapper.selectById(id);
        if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + id);
        }
        assertCanWrite(problem, cu);

        List<Long> ids = tagIds == null ? List.of() : tagIds;
        // 去重 + 校验存在 + 只允许叶子标签（标签库规则）
        List<Long> distinct = ids.stream().distinct().toList();
        for (Long tid : distinct) {
            Tag t = tid == null ? null : tagMapper.selectById(tid);
            if (t == null || Boolean.TRUE.equals(t.getDeleted())) {
                throw new IllegalArgumentException("标签不存在: id=" + tid);
            }
            if (Boolean.FALSE.equals(t.getIsLeaf())) {
                throw new IllegalArgumentException("只能挂叶子标签；「" + t.getName() + "」是非叶子，请选其子节点");
            }
        }
        tagRefMapper.deleteByProblemId(id);
        for (Long tid : distinct) {
            tagRefMapper.insertRef(id, tid);
        }
    }

    // ------------------------------------------------------------------
    // 权限辅助（供 controller / 其他服务调用）
    // ------------------------------------------------------------------

    /**
     * 校验题目存在且当前用户可写（更新/删除/设标签/传数据/传 checker 用），返回题目。
     *
     * @param permKey 对应的权限点（如 {@link PermKeys#PROBLEM_DATA} / {@link PermKeys#PROBLEM_CHECKER}），
     *                校验通过后再按 owner 规则判定「仅自己的 / 任意」
     */
    public Problem requireWritable(Long id, String permKey) {
        // 多校区 R7：编辑类闸门（problem.edit.own）放宽为 own / campus / any 任一；
        // 测试数据闸门（problem.data）同时放行学生本校区数据协作（problem.data.campus）；
        // 其余（problem.checker …）仍按各自权限点严格校验
        CurrentUser cu;
        if (PermKeys.PROBLEM_EDIT_OWN.equals(permKey)) {
            cu = requireWriteIdentity();
        } else if (PermKeys.PROBLEM_DATA.equals(permKey)) {
            cu = PermissionService.requireAny(PermKeys.PROBLEM_DATA, PermKeys.PROBLEM_DATA_CAMPUS);
        } else {
            cu = PermissionService.require(permKey, "仅教师或管理员可执行该操作");
        }
        Problem problem = problemMapper.selectById(id);
        if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + id);
        }
        assertCanWrite(problem, cu);
        return problem;
    }

    /** 校验当前用户可读某题测试数据：员工全站只读，或具备该题测试数据协作写权限。 */
    public void requireDataReadable(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        if (PermissionService.has(cu, PermKeys.PROBLEM_VIEW_STAFF)) {
            return;
        }
        requireWritable(id, PermKeys.PROBLEM_DATA);
    }

    /**
     * 校验当前用户可下载某题测试数据（zip 或单文件）：
     * <ul>
     *   <li>员工（{@code problem.view.staff}）：仅允许本校区或持 {@code problem.view.school}（站长/系统号恒放行）；</li>
     *   <li>其余角色：走 {@link #requireWritable(Long, String)}（如学生本校区数据协作 {@code problem.data.campus}）。</li>
     * </ul>
     */
    public void requireDataDownloadable(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        if (PermissionService.has(cu, PermKeys.PROBLEM_VIEW_STAFF)) {
            Problem problem = problemMapper.selectById(id);
            if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
                throw new ResourceNotFoundException("题目不存在: id=" + id);
            }
            if (!campusScope.withinCampus(cu, problem.getCampusId(), PermKeys.PROBLEM_VIEW_SCHOOL)) {
                throw new AccessDeniedException("无权下载其他校区的测试数据");
            }
            return;
        }
        requireWritable(id, PermKeys.PROBLEM_DATA);
    }

    /** 校验当前用户可查看题目员工信息（测试数据/checker 状态），否则 403。 */
    public void requireStaff() {
        PermissionService.require(PermKeys.PROBLEM_VIEW_STAFF, "仅教师或管理员可执行该操作");
    }

    /**
     * 校验题目存在且当前用户可见（题面读权限：公开题人人可见，非公开题仅员工），返回题目。
     */
    public Problem requireViewable(Long id) {
        Problem problem = problemMapper.selectById(id);
        if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + id);
        }
        if (!canView(problem)) {
            throw new ResourceNotFoundException("题目不存在: id=" + id);
        }
        return problem;
    }

    /**
     * 「可写题目」身份闸门（多校区 R7）：{@code problem.edit.own} / {@code problem.edit.campus}
     * / {@code problem.edit.any} 任一即可。
     *
     * <p>此前写死 {@code problem.edit.own}，导致只挂「校区题库维护」角色（只有
     * {@code problem.edit.campus}）的老师连入口闸门都过不了；具体能写哪道题仍由
     * {@link #assertCanWrite} 按校区 / owner 判定。</p>
     */
    private CurrentUser requireWriteIdentity() {
        CurrentUser cu = AuthUtils.requireUser();
        if (!PermissionService.hasAny(cu, PermKeys.PROBLEM_EDIT_OWN,
                PermKeys.PROBLEM_EDIT_CAMPUS, PermKeys.PROBLEM_EDIT_ANY, PermKeys.PROBLEM_CONTRIBUTE_CAMPUS)) {
            throw new AccessDeniedException("仅教师或管理员可执行该操作");
        }
        return cu;
    }

    private boolean usesContributorAccess(CurrentUser actor) {
        return PermissionService.hasAny(actor, PermKeys.PROBLEM_CONTRIBUTE_CAMPUS, PermKeys.PROBLEM_DATA_CAMPUS)
                && !PermissionService.hasAny(actor, PermKeys.PROBLEM_EDIT_ANY, PermKeys.PROBLEM_EDIT_CAMPUS)
                && !PermissionService.has(actor, PermKeys.IDENTITY_TEACHER);
    }

    private void assertCanWrite(Problem problem, CurrentUser cu) {
        if (usesContributorAccess(cu)) {
            if (!campusScope.withinCampus(cu, problem.getCampusId(), null)
                    || (!Boolean.TRUE.equals(problem.getIsPublic()) && !cu.id().equals(problem.getOwnerId()))) {
                throw new AccessDeniedException("只能编辑本校区公开题目或自己的本校区草稿");
            }
            boolean inAssessment = contestProblemMapper.exists(new LambdaQueryWrapper<ContestProblem>()
                    .eq(ContestProblem::getProblemId, problem.getId()).apply("""
                            contest_id IN (SELECT id FROM contest WHERE NOT deleted
                            AND (end_at IS NULL OR end_at > now()))
                            """));
            if (inAssessment) {
                throw new AccessDeniedException("比赛或作业结束后才能协作编辑题目");
            }
            return;
        }
        if (PermissionService.has(cu, PermKeys.PROBLEM_EDIT_ANY)) {
            return;
        }
        // 校区级（problem.edit.campus）：可改本校区任意题目
        if (PermissionService.has(cu, PermKeys.PROBLEM_EDIT_CAMPUS)) {
            Long own = campusScope.campusIdOf(cu);
            if (own != null && own.equals(problem.getCampusId())) {
                return;
            }
        }
        if (problem.getOwnerId() != null && problem.getOwnerId().equals(cu.id())
                && PermissionService.has(cu, PermKeys.PROBLEM_EDIT_OWN)) {
            return;
        }
        throw new AccessDeniedException("仅题目创建者或管理员可修改该题目");
    }

    /**
     * 当前用户能否查看该题目（题面详情）。
     *
     * <p><b>隐藏题（is_public=false）的严格口径（2026-10-22 站长要求）：</b>
     * 隐藏 = 真的访问不到，而不只是列表不显示。除以下三类人外，
     * 一律返回 404（连题目是否存在都不透露）：</p>
     * <ol>
     *   <li>教师/管理员（{@code problem.view.staff}）——全站可见；</li>
     *   <li>题目创建者本人（owner）——自己出的题总能看；</li>
     *   <li>该题被某个<b>已开赛</b>的比赛/作业挂载，且当前用户对其有参赛资格。</li>
     * </ol>
     *
     * <p>比赛未开始时（begin_at 未到），即使已报名也打不开——防止提前看题。</p>
     */
    private boolean canView(Problem problem) {
        CurrentUser cu = AuthUtils.currentUser();
        // 1) 教师/管理员：全站可见
        if (PermissionService.viewStaff(cu, PermKeys.PROBLEM_VIEW_STAFF)) {
            return true;
        }
        // 2) 公开题：所有人可见
        if (problem.getIsPublic() == null || problem.getIsPublic()) {
            return true;
        }
        // 3) 隐藏题：仅创建者本人，或「已开赛比赛/作业」的合格参赛者
        if (cu == null) {
            return false;
        }
        if (problem.getOwnerId() != null && problem.getOwnerId().equals(cu.id())) {
            return true;
        }
        // 注意：这只影响这道题本身能不能打开，**不进公共题库列表**（列表仍按 is_public 过滤）。
        return isVisibleViaContest(problem.getId(), cu.id());
    }

    /**
     * 这道题是否因为「用户可参与某个挂着它的比赛/作业」而可见。
     *
     * <p>用于比赛场景：比赛题目通常不公开（is_public=false），
     * 但参赛学生需要从比赛详情页点进去做题。</p>
     *
     * <p><b>时间窗口限制（2026-10-22）</b>：仅当比赛<b>已开始</b>时才对参赛者开放題面。
     * 比赛开始前（begin_at 未到）即使知道 pid 也打不开，防止提前看题；
     * 比赛结束后无需额外处理——结束后已不属盲测窗口，且已看过的不回收。</p>
     *
     * <p>判定口径：题目被某个未删除、已开赛的比赛/作业挂载，且当前用户对其有参赛资格
     * （显式报名或在比赛圈定的班级里）。没设 begin_at 视为已开赛（保持向后兼容）。</p>
     */
    private boolean isVisibleViaContest(Long problemId, Long userId) {
        if (problemId == null || userId == null) {
            return false;
        }
        OffsetDateTime now = OffsetDateTime.now();
        List<ContestProblem> refs = contestProblemMapper.selectList(
                new LambdaQueryWrapper<ContestProblem>().eq(ContestProblem::getProblemId, problemId));
        for (ContestProblem ref : refs) {
            Contest c = contestMapper.selectById(ref.getContestId());
            if (c == null || Boolean.TRUE.equals(c.getDeleted())) {
                continue;
            }
            // 未开赛 → 不对参赛者开放題面
            if (c.getBeginAt() != null && now.isBefore(c.getBeginAt())) {
                continue;
            }
            if (isEligibleForContest(c, userId)) {
                return true;
            }
        }
        return false;
    }

    /** 用户对该比赛/作业是否有参赛资格（显式报名，或属于比赛圈定的班级）。 */
    private boolean isEligibleForContest(Contest c, Long userId) {
        Long cnt = contestParticipantMapper.selectCount(
                new LambdaQueryWrapper<ContestParticipant>()
                        .eq(ContestParticipant::getContestId, c.getId())
                        .eq(ContestParticipant::getUserId, userId));
        if (cnt != null && cnt > 0) {
            return true;
        }
        if (c.getClazzId() != null && isClazzMember(c.getClazzId(), userId)) {
            return true;
        }
        List<ContestClazz> links = contestClazzMapper.selectList(
                new LambdaQueryWrapper<ContestClazz>().eq(ContestClazz::getContestId, c.getId()));
        for (ContestClazz l : links) {
            if (isClazzMember(l.getClazzId(), userId)) {
                return true;
            }
        }
        return false;
    }

    private boolean isClazzMember(Long clazzId, Long userId) {
        Long cnt = clazzMemberMapper.selectCount(
                new LambdaQueryWrapper<ClazzMember>()
                        .eq(ClazzMember::getClazzId, clazzId)
                        .eq(ClazzMember::getUserId, userId));
        return cnt != null && cnt > 0;
    }

    // ------------------------------------------------------------------
    // 内部辅助
    // ------------------------------------------------------------------

    private Map<Long, List<String>> loadTagNameMap(List<Long> problemIds) {
        if (problemIds == null || problemIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<String>> map = new HashMap<>();
        for (TagProblemJoin j : tagRefMapper.selectTagsByProblemIds(problemIds)) {
            map.computeIfAbsent(j.getProblemId(), k -> new ArrayList<>()).add(j.getName());
        }
        return map;
    }

    /** 批量取题目 owner 的用户名（ownerId → username），用于列表「上传者」列。 */
    private Map<Long, User> loadOwnerUserMap(List<Problem> records) {
        Map<Long, User> map = new HashMap<>();
        List<Long> ownerIds = records.stream().map(Problem::getOwnerId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (ownerIds.isEmpty()) return map;
        for (User u : userMapper.selectBatchIds(ownerIds)) map.put(u.getId(), u);
        return map;
    }

    private Map<Long, String> loadOwnerNameMap(List<Problem> records) {
        // 注意：返回必须是可含 null key 查询的 Map。Map.of() 不可变单例对 get(null) 会抛 NPE，
        // 而题目 owner_id 允许为 null（种子题/系统导入题），因此统一返回 HashMap。
        Map<Long, String> map = new HashMap<>();
        List<Long> ownerIds = records.stream()
                .map(Problem::getOwnerId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (ownerIds.isEmpty()) {
            return map;
        }
        for (User u : userMapper.selectBatchIds(ownerIds)) {
            map.put(u.getId(), u.getUsername());
        }
        return map;
    }

    private ProblemVO toVO(Problem p) {
        ProblemVO vo = new ProblemVO();
        vo.setId(p.getId());
        vo.setPid(p.getPid());
        vo.setTitle(p.getTitle());
        vo.setDifficulty(p.getDifficulty());
        vo.setTimeMs(p.getTimeMs());
        vo.setMemoryKb(p.getMemoryKb());
        vo.setType(p.getType());
        vo.setTotalScore(p.getTotalScore() == null ? 100 : p.getTotalScore());
        vo.setContent(p.getContent());
        vo.setHasData(problemDataStorage.hasData(p));
        // 客观题标准答案仅教师/管理员可见，避免泄漏给学生
        CurrentUser cu = AuthUtils.currentUser();
        if (PermissionService.viewStaff(cu, PermKeys.PROBLEM_VIEW_STAFF)) {
            vo.setObjectiveAnswers(p.getObjectiveAnswers());
        }
        vo.setIsPublic(p.getIsPublic());
        vo.setOwnerId(p.getOwnerId());
        vo.setCampusId(p.getCampusId());
        vo.setCreatedAt(p.getCreatedAt());
        vo.setUpdatedAt(p.getUpdatedAt());
        // 当前登录用户在该题的最高分 / AC 状态（未登录为 null）
        if (cu != null) {
            List<RecordMapper.UserProblemStatus> sts =
                    recordMapper.selectUserProblemStatuses(cu.id(), List.of(p.getId()));
            if (!sts.isEmpty()) {
                RecordMapper.UserProblemStatus st = sts.get(0);
                vo.setMyStatus(SubmitStatusSupport.format(st.getAc(), st.getMaxScore()));
            }
        }
        List<Tag> tags = tagRefMapper.selectTagsByProblemId(p.getId());
        for (Tag t : tags) {
            vo.getTags().add(t.getName());
        }
        // 防AI蜜罐提示文本
        vo.setAntiAiHint(antiAiService.getHintText(p.getId()));
        return vo;
    }

    private boolean pidExists(String pid) {
        Long count = problemMapper.selectCount(new LambdaQueryWrapper<Problem>()
                .eq(Problem::getPid, pid));
        return count != null && count > 0;
    }

    /** 题目总分归一化：null 默认 100；必须 &gt; 0（与 contest_problem.score 口径一致：非法值回退 100）。 */
    static int normalizeTotalScore(Integer totalScore) {
        if (totalScore == null) {
            return 100;
        }
        if (totalScore <= 0) {
            throw new IllegalArgumentException("totalScore 必须 > 0");
        }
        return totalScore;
    }
}