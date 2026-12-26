package com.ojtime.web.solution;

import com.ojtime.web.contest.OiContestGuard;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.sensitive.SensitiveGuard;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.solution.dto.SolutionCreateRequest;
import com.ojtime.web.solution.dto.SolutionDetailVO;
import com.ojtime.web.solution.dto.SolutionReviewEvent;
import com.ojtime.web.solution.dto.SolutionListItemVO;
import com.ojtime.web.solution.dto.SolutionPageVO;
import com.ojtime.web.reaction.ReactionService;
import com.ojtime.web.pageview.PageViewService;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.solution.dto.SolutionUpdateRequest;
import com.ojtime.web.solution.entity.Solution;
import com.ojtime.web.message.mute.MuteGuard;
import com.ojtime.web.message.mute.MuteScope;
import com.ojtime.web.solution.mapper.SolutionMapper;
import com.ojtime.web.version.ContentActions;
import com.ojtime.web.version.ContentTypes;
import com.ojtime.web.version.ContentVersionService;
import com.ojtime.web.version.dto.ContentVersionVO;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 题解服务（阶段19）：题目题解独立模块，与讨论区解耦。
 *
 * <p>权限规则：</p>
 * <ul>
 *   <li>公开读：列表/详情未登录可读，仅返回未软删内容。</li>
 *   <li>发布：{@code solution.post}（所有登录用户）。</li>
 *   <li>编辑/删除：作者本人 或 {@code solution.moderate}（teacher 起）。</li>
 * </ul>
 *
 * <p>审核（2026-10-07）：学生提交的题解 status=pending（待审），教师/管理员身份
 * （identity.teacher / identity.admin）提交的直接 approved。可见性：普通用户/匿名仅
 * approved；作者可看自己的全部；{@code solution.moderate} 可看全部。审核入口
 * {@code review(id, action, reason)}（reject 必填理由）。</p>
 */
@Service
public class SolutionService {

    private static final int MAX_TITLE_LENGTH = 255;
    private static final int MAX_CONTENT_LENGTH = 65535;
    private static final int MAX_REVIEW_REASON_LENGTH = 500;

    private static final String STATUS_PENDING = Solution.STATUS_PENDING;
    private static final String STATUS_APPROVED = Solution.STATUS_APPROVED;
    private static final String STATUS_REJECTED = Solution.STATUS_REJECTED;

    private final SolutionMapper solutionMapper;
    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final UserMapper userMapper;
    private final ProblemMapper problemMapper;
    /** 学生发题解前校验 AC 门槛用（2026-11-11）。 */
    private final RecordMapper recordMapper;
    private final ContentVersionService versionService;
    private final ReactionService reactionService;
    private final PageViewService pageViewService;
    /** OI 赛中盲测判定 */
    private final OiContestGuard oiContestGuard;
    private final RoleService roleService;
    private final ApplicationEventPublisher events;

    /** 作者名按统一实名可见性规则生成的「展示名」（阶段55 口径，2026-10-07 接入讨论/题解）。 */
    private final RealnameMasker realnameMasker;

    public SolutionService(SolutionMapper solutionMapper,
                          UserMapper userMapper,
                          ProblemMapper problemMapper,
                          RecordMapper recordMapper,
                          ContentVersionService versionService,
                          ReactionService reactionService,
                          PageViewService pageViewService,
                          RoleService roleService,
                          RealnameMasker realnameMasker,
                          OiContestGuard oiContestGuard, ApplicationEventPublisher events,
                          com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.solutionMapper = solutionMapper;
        this.userMapper = userMapper;
        this.problemMapper = problemMapper;
        this.recordMapper = recordMapper;
        this.versionService = versionService;
        this.reactionService = reactionService;
        this.pageViewService = pageViewService;
        this.roleService = roleService;
        this.realnameMasker = realnameMasker;
        this.oiContestGuard = oiContestGuard;
        this.events = events;
    }

    // ------------------------------------------------------------------
    // 公开读
    // ------------------------------------------------------------------

    /**
     * 公开分页列表：未软删；
     * 过滤优先级：problemId 优先，其次 difficulty（按关联题目难度）与 keyword（标题模糊）；
     * authorId（147）可独立叠加，用于「某人的题解」；排序 created_at DESC。
     *
     * <p>默认只返回已通过题解。本人和审核员可显式查询其他审核状态。</p>
     */
    public SolutionPageVO list(long page, long size, Long problemId, Integer difficulty,
                               String keyword, Long authorId, String status, boolean mine) {
        CurrentUser me = mine ? AuthUtils.requireUser() : AuthUtils.currentUser();
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        // 题解封存：非 staff 用户在比赛未结束期间不给看（教师/管理员放行）
        if (problemId != null && (oiContestGuard.shouldHideSolutionsAndDiscussions(problemId) || awaitsJourneyAttempt(problemId))) {
            SolutionPageVO empty = new SolutionPageVO();
            empty.setTotal(0);
            empty.setPage(p);
            empty.setSize(s);
            return empty;
        }
        if (problemId != null && oiContestGuard.isBlindForProblem(problemId)) {
            SolutionPageVO empty = new SolutionPageVO();
            empty.setTotal(0);
            empty.setPage(p);
            empty.setSize(s);
            return empty;
        }

        boolean reviewer = canReview(me);
        String requestedStatus = normalizeStatus(status);
        LambdaQueryWrapper<Solution> qw = new LambdaQueryWrapper<>();
        qw.eq(Solution::getDeleted, false);
        if (!mine && reviewer && requestedStatus != null && !STATUS_APPROVED.equals(requestedStatus)) {
            filterReviewCampus(qw, me);
            if (!PermissionService.has(me, PermKeys.SOLUTION_MODERATE)) {
                qw.ne(Solution::getAuthorId, me.id());
            }
        }
        if (problemId == null && me != null && oiContestGuard.shouldBlind()) {
            qw.notInSql(Solution::getProblemId,"select problem_id from journey_waiting_for_attempt(" + me.id() + ")");
        }
        // 全局列表（未指定 problemId）也要排除「未结束比赛」里的题目（staff 放行）
        if (problemId == null && oiContestGuard.shouldBlind()) {
            qw.notInSql(Solution::getProblemId,
                    "SELECT DISTINCT cp.problem_id FROM contest_problem cp "
                            + "JOIN contest c ON c.id = cp.contest_id "
                            + "WHERE c.deleted = false AND (c.end_at IS NULL OR c.end_at > now()) AND " + oiContestGuard.unfinishedForViewer("c"));
        }
        if (problemId != null) {
            qw.eq(Solution::getProblemId, problemId);
        } else if (difficulty != null) {
            // 按关联题目难度过滤（仅未删题目）
            qw.inSql(Solution::getProblemId,
                    "SELECT id FROM problem WHERE deleted = false AND difficulty = " + difficulty.intValue());
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.apply("lower(title) LIKE lower({0})", "%" + keyword.trim() + "%");
        }
        Long targetAuthor = mine ? me.id() : authorId;
        if (targetAuthor != null) {
            qw.eq(Solution::getAuthorId, targetAuthor);
        }
        if (mine) {
            if (requestedStatus != null) qw.eq(Solution::getStatus, requestedStatus);
        } else {
            qw.eq(Solution::getStatus, reviewer && requestedStatus != null ? requestedStatus : STATUS_APPROVED);
        }
        if (reviewer && !mine && STATUS_REJECTED.equals(requestedStatus)) {
            qw.orderByDesc(Solution::getReviewedAt);
        }
        qw.orderByDesc(Solution::getCreatedAt, Solution::getId);
        Page<Solution> result = solutionMapper.selectPage(new Page<>(p, s), qw);

        List<Solution> records = result.getRecords();
        Map<Long, String> names = loadAuthorNames(records.stream().map(Solution::getAuthorId).toList());
        Map<Long, Problem> problems = loadProblems(records.stream().map(Solution::getProblemId).toList());

        SolutionPageVO vo = new SolutionPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        java.util.List<Long> solIds = records.stream().map(Solution::getId).toList();
        java.util.Map<Long, Long> likeCounts = reactionService.counts(ReactionService.TYPE_SOLUTION, solIds);
        java.util.Set<Long> myLikes = reactionService.likedIds(ReactionService.TYPE_SOLUTION, me == null ? null : me.id(), solIds);
        for (Solution sol : records) {
            SolutionListItemVO it = toListItem(sol, names.get(sol.getAuthorId()), problems.get(sol.getProblemId()));
            it.setLikeCount(likeCounts.getOrDefault(sol.getId(), 0L));
            it.setLikedByMe(myLikes.contains(sol.getId()));
            if (mine || (reviewer && requestedStatus != null)) {
                it.setReviewReason(sol.getReviewReason());
                it.setReviewedAt(sol.getReviewedAt());
                it.setReviewRound(sol.getReviewRound());
                it.setReviewVersion(reviewVersion(sol));
            }
            vo.getItems().add(it);
        }
        return vo;
    }

    /** 公开详情：未软删且对当前用户可见；浏览量原子 +1 后返回正文 + 关联题目 + 作者。 */
    @Transactional
    public SolutionDetailVO get(Long id) {
        Solution viewed = requireVisible(id);
        CurrentUser viewer = AuthUtils.currentUser();
        if (viewer != null) solutionMapper.noteView(viewer.id(), viewed.getProblemId());
        // 按自然日去重：同一人当天首次浏览才 +1
        if (pageViewService.touch("solution", id)) {
            solutionMapper.update(null, new LambdaUpdateWrapper<Solution>()
                    .eq(Solution::getId, id)
                    .setSql("views = views + 1"));
        }
        return buildDetail(solutionMapper.selectById(id));
    }

    // ------------------------------------------------------------------
    // 写操作
    // ------------------------------------------------------------------

    /**
     * 发布题解（solution.post）；problemId 必填且必须存在。
     *
     * <p>审核：作者若为教师/管理员身份（identity.teacher / identity.admin）→ 直接 approved；
     * 否则（学生）→ pending（待审，需审核通过才对外显示）。</p>
     */
    @Audit(action = "solution.create", targetType = "solution")
    @Transactional
    public SolutionDetailVO create(SolutionCreateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.SOLUTION_POST, "请登录后发布题解");
        MuteGuard.check(cu.id(), MuteScope.SOLUTION);

        Long problemId = req == null ? null : req.getProblemId();
        if (problemId == null || problemId <= 0L) {
            throw new IllegalArgumentException("必须关联一道题目");
        }
        requireProblemExists(problemId);

        String title = trim(req.getTitle());
        if (title.isEmpty()) {
            throw new IllegalArgumentException("标题不能为空");
        }
        if (title.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("标题不能超过 " + MAX_TITLE_LENGTH + " 字符");
        }
        String content = req.getContent();
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("正文不能为空");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("正文过长");
        }

        ContentLimitService.check(LimitSettings.SOLUTION_TITLE, title);
        ContentLimitService.check(LimitSettings.SOLUTION_CONTENT, content);

        title = SensitiveGuard.check(cu.id(), MuteScope.SOLUTION, title);
        content = SensitiveGuard.check(cu.id(), MuteScope.SOLUTION, content);

        boolean teacherIdentity = roleService.isTeacherIdentity(cu.id());

        // AC 门槛（2026-11-11）：学生发题解必须先 AC 本题；教师身份豁免（官方题解照常发布）。
        // 只拦 create，update / 题解回复 / 教师操作不受影响。
        // 走索引 idx_record_user_problem_status(user_id, problem_id, status)。
        if (!teacherIdentity) {
            Long acCount = recordMapper.selectCount(new LambdaQueryWrapper<Record>()
                    .eq(Record::getUserId, cu.id())
                    .eq(Record::getProblemId, problemId)
                    .eq(Record::getStatus, "AC"));
            if (acCount == null || acCount == 0L) {
                throw new IllegalArgumentException("请先独立通过（AC）本题后再发布题解");
            }
        }

        Solution sol = new Solution();
        sol.setProblemId(problemId);
        sol.setTitle(title);
        sol.setContent(content);
        sol.setAuthorId(cu.id());
        sol.setViews(0);
        sol.setDeleted(false);
        sol.setStatus(teacherIdentity ? STATUS_APPROVED : STATUS_PENDING);
        sol.setReviewRound(1);
        if (teacherIdentity) {
            // 免审直接通过，记录审核信息以便追溯
            sol.setReviewedAt(OffsetDateTime.now());
            sol.setReviewedBy(cu.id());
        }
        solutionMapper.insert(sol);
        if (STATUS_PENDING.equals(sol.getStatus())) {
            solutionMapper.insertReviewEvent(sol, "submitted", STATUS_PENDING, null, OffsetDateTime.now());
            publishPending(sol);
        }
        return buildDetail(solutionMapper.selectById(sol.getId()));
    }

    /** 编辑题解（作者 或 solution.moderate）。 */
    @Audit(action = "solution.update", targetType = "solution", idArg = 0)
    @Transactional
    public SolutionDetailVO update(Long id, SolutionUpdateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        Solution sol = requireVisible(id, true);
        assertEditable(sol, cu);
        // 补丁A：作者编辑自己的题解同样受禁言约束（版主审核编辑不受限）
        if (sol.getAuthorId() != null && sol.getAuthorId().equals(cu.id())) {
            MuteGuard.check(cu.id(), MuteScope.SOLUTION);
        }
        String previousStatus = sol.getStatus();
        String oldTitle = sol.getTitle();
        String oldContent = sol.getContent();
        Long oldProblemId = sol.getProblemId();
        AuditContext.before(sol);
        // 版本留档：存「编辑前」的上一版
        versionService.record(ContentTypes.SOLUTION, id, sol.getTitle(), sol.getContent(),
                ContentActions.EDIT, cu.id());

        if (req.getTitle() != null) {
            String title = trim(req.getTitle());
            if (title.isEmpty()) {
                throw new IllegalArgumentException("标题不能为空");
            }
            if (title.length() > MAX_TITLE_LENGTH) {
                throw new IllegalArgumentException("标题不能超过 " + MAX_TITLE_LENGTH + " 字符");
            }
            sol.setTitle(title);
        }
        if (req.getContent() != null) {
            if (req.getContent().isBlank()) {
                throw new IllegalArgumentException("正文不能为空");
            }
            sol.setContent(req.getContent());
        }
        if (req.getProblemId() != null) {
            if (req.getProblemId() <= 0L) {
                throw new IllegalArgumentException("必须关联一道题目");
            }
            requireProblemExists(req.getProblemId());
            sol.setProblemId(req.getProblemId());
        }
        ContentLimitService.check(LimitSettings.SOLUTION_TITLE, sol.getTitle());
        ContentLimitService.check(LimitSettings.SOLUTION_CONTENT, sol.getContent());
        sol.setTitle(SensitiveGuard.check(cu.id(), MuteScope.SOLUTION, sol.getTitle()));
        sol.setContent(SensitiveGuard.check(cu.id(), MuteScope.SOLUTION, sol.getContent()));
        sol.setUpdatedAt(OffsetDateTime.now());
        boolean changed = !Objects.equals(oldTitle, sol.getTitle())
                || !Objects.equals(oldContent, sol.getContent())
                || !Objects.equals(oldProblemId, sol.getProblemId());
        boolean needsReview = changed && cu.id().equals(sol.getAuthorId()) && !roleService.isTeacherIdentity(cu.id());
        if (needsReview) {
            boolean requeued = !STATUS_PENDING.equals(previousStatus);
            if (requeued) sol.setReviewRound(sol.getReviewRound() + 1);
            solutionMapper.update(null, new LambdaUpdateWrapper<Solution>()
                    .eq(Solution::getId, id)
                    .set(Solution::getTitle, sol.getTitle())
                    .set(Solution::getContent, sol.getContent())
                    .set(Solution::getProblemId, sol.getProblemId())
                    .set(Solution::getUpdatedAt, sol.getUpdatedAt())
                    .set(Solution::getStatus, STATUS_PENDING)
                    .set(Solution::getReviewRound, sol.getReviewRound())
                    .set(Solution::getReviewReason, null)
                    .set(Solution::getReviewedBy, null)
                    .set(Solution::getReviewedAt, null));
            solutionMapper.insertReviewEvent(sol, requeued ? "submitted" : "revised", STATUS_PENDING, null, sol.getUpdatedAt());
            if (requeued) publishPending(sol);
            return buildDetail(solutionMapper.selectById(id));
        }
        solutionMapper.updateById(sol);
        if (changed && STATUS_PENDING.equals(previousStatus)) {
            solutionMapper.insertReviewEvent(sol, "revised", STATUS_PENDING, null, sol.getUpdatedAt());
        }
        return buildDetail(sol);
    }

    /** 删除题解（作者 或 solution.moderate；软删）。 */
    @Audit(action = "solution.delete", targetType = "solution", idArg = 0)
    @Transactional
    public void delete(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Solution sol = requireVisible(id, true);
        assertEditable(sol, cu);
        AuditContext.before(sol);
        // 版本留档：存「删除前」的内容
        versionService.record(ContentTypes.SOLUTION, id, sol.getTitle(), sol.getContent(),
                ContentActions.DELETE, cu.id());
        sol.setDeleted(true);
        sol.setUpdatedAt(OffsetDateTime.now());
        solutionMapper.updateById(sol);
    }

    // ------------------------------------------------------------------
    // 审核（2026-10-07）
    // ------------------------------------------------------------------

    /**
     * 审核题解：approve（通过）/ reject（驳回，必填理由）。
     *
     * <p>需 {@code solution.moderate}。驳回理由作者可见；通过时清空当前驳回理由，历史决定单独保存。</p>
     */
    @Audit(action = "solution.review", targetType = "solution", idArg = 0)
    @Transactional
    public SolutionDetailVO review(Long id, String action, String reason, String expectedVersion) {
        CurrentUser cu = PermissionService.requireAny(PermKeys.SOLUTION_MODERATE, PermKeys.SOLUTION_REVIEW_CAMPUS);
        Solution sol = findForUpdate(id);
        if (sol == null || Boolean.TRUE.equals(sol.getDeleted())) {
            throw new ResourceNotFoundException("题解不存在: id=" + id);
        }
        if (!canReviewAuthor(cu, sol.getAuthorId())) {
            throw new AccessDeniedException("只能审核有权限范围内的题解，学生协作者不能审核自己的题解");
        }
        if (!PermissionService.has(cu, PermKeys.SOLUTION_MODERATE)) {
            if (!STATUS_PENDING.equals(sol.getStatus())) {
                throw new IllegalArgumentException("学生协作者只能审核待审题解");
            }
            if (oiContestGuard.shouldHideSolutionsAndDiscussions(sol.getProblemId()) || awaitsJourneyAttempt(sol.getProblemId())) {
                throw new AccessDeniedException("该题解目前处于赛事或训练保护范围内");
            }
        }
        if (expectedVersion != null && !expectedVersion.equals(reviewVersion(sol))) {
            throw new IllegalArgumentException("题解内容或审核状态已更新，请重新查看后再审核");
        }
        AuditContext.before(sol);

        String act = action == null ? "" : action.trim().toLowerCase();
        String newStatus;
        String newReason;
        if (act.equals("approve") || act.equals("approved") || act.equals("pass")) {
            newStatus = STATUS_APPROVED;
            newReason = null;
        } else if (act.equals("reject") || act.equals("rejected")) {
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("驳回题解必须填写理由");
            }
            String r = reason.trim();
            newReason = r.length() > MAX_REVIEW_REASON_LENGTH ? r.substring(0, MAX_REVIEW_REASON_LENGTH) : r;
            newStatus = STATUS_REJECTED;
        } else {
            throw new IllegalArgumentException("未知的审核动作: " + action);
        }

        OffsetDateTime now = OffsetDateTime.now();
        solutionMapper.update(null, new LambdaUpdateWrapper<Solution>()
                .eq(Solution::getId, id)
                .set(Solution::getStatus, newStatus)
                .set(Solution::getReviewReason, newReason)
                .set(Solution::getReviewedAt, now)
                .set(Solution::getReviewedBy, cu.id())
                .set(Solution::getUpdatedAt, now));
        solutionMapper.insertReviewEvent(sol, "decision", newStatus, newReason, now);
        if (STATUS_REJECTED.equals(newStatus) && (!STATUS_REJECTED.equals(sol.getStatus())
                || !Objects.equals(sol.getReviewReason(), newReason))) {
            events.publishEvent(new SolutionReviewNotifier.Rejected(id, sol.getAuthorId(), newReason));
        }
        return buildDetail(solutionMapper.selectById(id));
    }

    /** 待审题解数量（需 solution.moderate）。 */
    public long pendingCount() {
        CurrentUser pcCu = PermissionService.requireAny(PermKeys.SOLUTION_MODERATE, PermKeys.SOLUTION_REVIEW_CAMPUS);
        LambdaQueryWrapper<Solution> pcQw = new LambdaQueryWrapper<Solution>()
                .eq(Solution::getDeleted, false)
                .eq(Solution::getStatus, STATUS_PENDING);
        filterReviewCampus(pcQw, pcCu);
        if (!PermissionService.has(pcCu, PermKeys.SOLUTION_MODERATE)) {
            pcQw.ne(Solution::getAuthorId, pcCu.id());
        }
        Long n = solutionMapper.selectCount(pcQw);
        return n == null ? 0L : n;
    }

    /**
     * 点赞前校验目标题解对当前用户可见（不可见 → 404，避免对 pending/rejected 题解刷赞）。
     */
    public void requireReactable(Long id) {
        requireVisible(id);
    }

    // ------------------------------------------------------------------
    // 版本历史
    // ------------------------------------------------------------------

    private static String reviewVersion(Solution sol) {
        return sol.getStatus() + ":" + sol.getReviewRound() + ":" + sol.getUpdatedAt();
    }

    public List<SolutionReviewEvent> reviewHistory(Long id, long before) {
        requireVersionView(id);
        return solutionMapper.reviewHistory(id, Math.max(0, before));
    }

    /** 历史版本列表（作者本人 或 题解版主）。 */
    public List<ContentVersionVO> versions(Long id) {
        requireVersionView(id);
        return maskOperatorNames(versionService.list(ContentTypes.SOLUTION, id));
    }

    /** 查看某历史版本正文（作者本人 或 题解版主）。 */
    public ContentVersionVO version(Long id, int versionNo) {
        requireVersionView(id);
        ContentVersionVO vo = versionService.get(ContentTypes.SOLUTION, id, versionNo);
        if (vo == null) {
            throw new ResourceNotFoundException("历史版本不存在: v" + versionNo);
        }
        return maskOperatorNames(List.of(vo)).get(0);
    }

    /** 回滚到某历史版本（题解版主）；回滚动作本身也留档，可再回滚；软删题解会被恢复显示。 */
    @Audit(action = "solution.rollback", targetType = "solution", idArg = 0)
    @Transactional
    public SolutionDetailVO rollback(Long id, int versionNo) {
        CurrentUser cu = PermissionService.require(PermKeys.SOLUTION_MODERATE, "仅教师及以上可回滚题解");
        Solution sol = findForUpdate(id);
        if (sol == null) {
            throw new ResourceNotFoundException("题解不存在: id=" + id);
        }
        if (!campusScope.coversAuthor(cu, sol.getAuthorId(), PermKeys.SOLUTION_MODERATE_SCHOOL)) {
            throw new AccessDeniedException("无权处理其他校区学生的题解");
        }
        ContentVersionVO target = versionService.get(ContentTypes.SOLUTION, id, versionNo);
        if (target == null) {
            throw new ResourceNotFoundException("历史版本不存在: v" + versionNo);
        }
        AuditContext.before(sol);
        versionService.record(ContentTypes.SOLUTION, id, sol.getTitle(), sol.getContent(),
                ContentActions.ROLLBACK, cu.id());
        sol.setTitle(target.getTitle());
        sol.setContent(target.getContent());
        sol.setDeleted(false);
        sol.setUpdatedAt(OffsetDateTime.now());
        solutionMapper.updateById(sol);
        if (STATUS_PENDING.equals(sol.getStatus())) {
            solutionMapper.insertReviewEvent(sol, "revised", STATUS_PENDING, null, sol.getUpdatedAt());
        }
        return buildDetail(solutionMapper.selectById(id));
    }

    /** 版本查看权限：作者本人 或 题解版主（已软删题解仅版主可见历史）。 */
    private void requireVersionView(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Solution sol = solutionMapper.selectById(id);
        if (sol == null) {
            throw new ResourceNotFoundException("题解不存在: id=" + id);
        }
        boolean mod = PermissionService.has(cu, PermKeys.SOLUTION_MODERATE)
                && campusScope.coversAuthor(cu, sol.getAuthorId(), PermKeys.SOLUTION_MODERATE_SCHOOL);
        if (Boolean.TRUE.equals(sol.getDeleted())) {
            if (!mod) {
                throw new ResourceNotFoundException("题解不存在: id=" + id);
            }
            return;
        }
        boolean author = sol.getAuthorId() != null && sol.getAuthorId().equals(cu.id());
        if (!author && !mod) {
            throw new AccessDeniedException("无权查看该题解的历史版本");
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 组装详情 VO。 */
    private SolutionDetailVO buildDetail(Solution sol) {
        SolutionDetailVO vo = new SolutionDetailVO();
        vo.setId(sol.getId());
        vo.setTitle(sol.getTitle());
        vo.setContent(sol.getContent());
        vo.setProblemId(sol.getProblemId());
        Problem p = sol.getProblemId() == null ? null : problemMapper.selectById(sol.getProblemId());
        if (p != null && !Boolean.TRUE.equals(p.getDeleted())) {
            vo.setProblemPid(p.getPid());
            vo.setProblemTitle(p.getTitle());
            vo.setProblemDifficulty(p.getDifficulty());
        }
        vo.setAuthorId(sol.getAuthorId());
        vo.setAuthorName(loadAuthorNames(List.of(sol.getAuthorId())).get(sol.getAuthorId()));
        vo.setViews(sol.getViews());
        vo.setCreatedAt(sol.getCreatedAt());
        vo.setUpdatedAt(sol.getUpdatedAt());
        vo.setStatus(sol.getStatus());
        vo.setReviewReason(sol.getReviewReason());
        vo.setReviewRound(sol.getReviewRound());
        vo.setReviewedAt(sol.getReviewedAt());
        vo.setReviewedBy(sol.getReviewedBy());
        vo.setLikeCount(reactionService.count(ReactionService.TYPE_SOLUTION, sol.getId()));
        com.ojtime.web.auth.CurrentUser me = AuthUtils.currentUser();
        vo.setLikedByMe(reactionService.likedBy(ReactionService.TYPE_SOLUTION, sol.getId(), me == null ? null : me.id()));
        return vo;
    }

    /**
     * 取「未软删且对当前用户可见」的题解，不可见统一抛 404（不泄露存在性）。
     * 可见性：approved 公开；pending/rejected 仅作者本人 与 solution.moderate。
     */
    private boolean awaitsJourneyAttempt(Long pid) {
        CurrentUser cu=AuthUtils.currentUser();
        return cu!=null && oiContestGuard.shouldBlind() && solutionMapper.awaitsAttempt(cu.id(),pid);
    }

    Solution requireVisible(Long id) {
        return requireVisible(id, false);
    }

    private Solution findForUpdate(Long id) {
        return solutionMapper.selectOne(new LambdaQueryWrapper<Solution>()
                .eq(Solution::getId, id).last("FOR UPDATE"));
    }

    private Solution requireVisible(Long id, boolean lock) {
        Solution sol = lock ? findForUpdate(id) : solutionMapper.selectById(id);
        if (sol == null || Boolean.TRUE.equals(sol.getDeleted())) {
            throw new ResourceNotFoundException("题解不存在: id=" + id);
        }
        CurrentUser viewer = AuthUtils.currentUser();
        if (viewer != null && oiContestGuard.shouldBlind() &&
                (solutionMapper.activeAssessment(viewer.id(),sol.getProblemId()) || awaitsJourneyAttempt(sol.getProblemId()))) {
            throw new AccessDeniedException("请在摸底结束或尝试当前阶段题目后查看题解");
        }
        if (STATUS_APPROVED.equals(sol.getStatus())) {
            return sol;
        }
        CurrentUser me = AuthUtils.currentUser();
        boolean author = me != null && me.id() != null && sol.getAuthorId() != null
                && sol.getAuthorId().equals(me.id());
        if (author || canReviewAuthor(me, sol.getAuthorId())) {
            return sol;
        }
        throw new ResourceNotFoundException("题解不存在: id=" + id);
    }

    private void assertEditable(Solution sol, CurrentUser cu) {
        if (!sol.getAuthorId().equals(cu.id()) && !(PermissionService.has(cu, PermKeys.SOLUTION_MODERATE)
                && campusScope.coversAuthor(cu, sol.getAuthorId(), PermKeys.SOLUTION_MODERATE_SCHOOL))) {
            throw new AccessDeniedException("无权操作该题解");
        }
    }

    private boolean canReview(CurrentUser actor) {
        return PermissionService.hasAny(actor, PermKeys.SOLUTION_MODERATE, PermKeys.SOLUTION_REVIEW_CAMPUS);
    }

    private boolean canReviewAuthor(CurrentUser actor, Long authorId) {
        return canReview(actor)
                && (PermissionService.has(actor, PermKeys.SOLUTION_MODERATE) || !actor.id().equals(authorId))
                && campusScope.coversAuthor(actor, authorId,
                PermissionService.has(actor, PermKeys.SOLUTION_MODERATE) ? PermKeys.SOLUTION_MODERATE_SCHOOL : null);
    }

    private void filterReviewCampus(LambdaQueryWrapper<Solution> query, CurrentUser actor) {
        String schoolKey = PermissionService.has(actor, PermKeys.SOLUTION_MODERATE)
                ? PermKeys.SOLUTION_MODERATE_SCHOOL : null;
        Long campusId = campusScope.resolve(actor, null, schoolKey);
        query.apply(campusId != null, "author_id IN (SELECT id FROM users WHERE campus_id = {0})", campusId);
    }

    private void publishPending(Solution solution) {
        events.publishEvent(new SolutionReviewNotifier.Pending(solution.getId(), solution.getAuthorId(), solution.getReviewRound()));
    }

    private void requireProblemExists(Long id) {
        Problem p = problemMapper.selectById(id);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            throw new IllegalArgumentException("关联题目不存在：id=" + id);
        }
    }

    private SolutionListItemVO toListItem(Solution sol, String authorName, Problem problem) {
        SolutionListItemVO vo = new SolutionListItemVO();
        vo.setId(sol.getId());
        vo.setTitle(sol.getTitle());
        vo.setProblemId(sol.getProblemId());
        if (problem != null) {
            vo.setProblemPid(problem.getPid());
            vo.setProblemTitle(problem.getTitle());
            vo.setProblemDifficulty(problem.getDifficulty());
        }
        vo.setAuthorId(sol.getAuthorId());
        vo.setAuthorName(authorName);
        vo.setViews(sol.getViews());
        vo.setCreatedAt(sol.getCreatedAt());
        vo.setStatus(sol.getStatus());
        return vo;
    }

    /** 规范化审核状态入参；非法/空 → null（表示不过滤）。 */
    private static String normalizeStatus(String s) {
        if (s == null) {
            return null;
        }
        String v = s.trim().toLowerCase();
        if (v.isEmpty()) {
            return null;
        }
        if (STATUS_PENDING.equals(v) || STATUS_APPROVED.equals(v) || STATUS_REJECTED.equals(v)) {
            return v;
        }
        return null;
    }

    /**
     * 批量取作者「展示名」：按统一实名可见性规则（{@link RealnameMasker#displayName}）
     * 生成 —— 可见真名且真名非空则返回真名，否则回退用户名。
     * 查看者取当前登录用户（匿名 → 只看到用户名）。
     */
    Map<Long, String> loadAuthorNames(List<Long> authorIds) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Long id : authorIds) {
            if (id != null) {
                ids.add(id);
            }
        }
        Map<Long, String> names = new HashMap<>();
        if (ids.isEmpty()) {
            return names;
        }
        CurrentUser viewer = AuthUtils.currentUser();
        for (User u : userMapper.selectBatchIds(ids)) {
            names.put(u.getId(), realnameMasker.displayName(u.getUsername(), u.getRealname(), u.getId(), viewer));
        }
        return names;
    }

    /** 批量取题目（过滤软删），列表页避免 N+1。 */
    private Map<Long, Problem> loadProblems(Collection<Long> problemIds) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Long id : problemIds) {
            if (id != null) {
                ids.add(id);
            }
        }
        Map<Long, Problem> map = new HashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        for (Problem p : problemMapper.selectBatchIds(ids)) {
            if (!Boolean.TRUE.equals(p.getDeleted())) {
                map.put(p.getId(), p);
            }
        }
        return map;
    }

    /**
     * 把版本历史 VO 的 {@code operatorName} 按统一实名可见性规则改写为「展示名」
     * （题解模块；操作人只可能是作者本人或题解版主，展示名以查看者视角生成）。
     */
    private List<ContentVersionVO> maskOperatorNames(List<ContentVersionVO> list) {
        if (list == null || list.isEmpty()) {
            return list;
        }
        Set<Long> opIds = new LinkedHashSet<>();
        for (ContentVersionVO v : list) {
            if (v.getOperatorId() != null) {
                opIds.add(v.getOperatorId());
            }
        }
        Map<Long, String> names = new HashMap<>();
        if (!opIds.isEmpty()) {
            CurrentUser viewer = AuthUtils.currentUser();
            for (User u : userMapper.selectBatchIds(opIds)) {
                names.put(u.getId(), realnameMasker.displayName(u.getUsername(), u.getRealname(), u.getId(), viewer));
            }
        }
        for (ContentVersionVO v : list) {
            if (v.getOperatorId() != null) {
                v.setOperatorName(names.get(v.getOperatorId()));
            }
        }
        return list;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
