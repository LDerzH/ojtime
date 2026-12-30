package com.ojtime.web.discussion;

import com.ojtime.web.contest.OiContestGuard;
import com.ojtime.web.pageview.PageViewService;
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
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.discussion.dto.DiscussionCreateRequest;
import com.ojtime.web.discussion.dto.DiscussionDetailVO;
import com.ojtime.web.discussion.dto.DiscussionListItemVO;
import com.ojtime.web.discussion.dto.DiscussionModerateRequest;
import com.ojtime.web.discussion.dto.DiscussionPageVO;
import com.ojtime.web.discussion.dto.DiscussionReplyRequest;
import com.ojtime.web.discussion.dto.DiscussionReplyVO;
import com.ojtime.web.discussion.dto.DiscussionUpdateRequest;
import com.ojtime.web.discussion.entity.Discussion;
import com.ojtime.web.discussion.mapper.DiscussionMapper;
import com.ojtime.web.message.mute.MuteGuard;
import com.ojtime.web.ratelimit.RateLimitGuard;
import com.ojtime.web.ratelimit.RateScope;
import com.ojtime.web.message.mute.MuteScope;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.version.ContentActions;
import com.ojtime.web.version.ContentTypes;
import com.ojtime.web.version.ContentVersionService;
import com.ojtime.web.version.dto.ContentVersionVO;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 讨论区服务（阶段17/18）：全站讨论 + 每题讨论/题解 + 比赛讨论。
 *
 * <p>权限规则：</p>
 * <ul>
 *   <li>公开读：列表/详情未登录可读，仅返回未软删内容，软删统一过滤。</li>
 *   <li>发帖/回复：{@code discuss.post}（所有登录用户）。</li>
 *   <li>编辑/删除：作者本人 或 {@code discuss.moderate}。</li>
 *   <li>版主操作（置顶/精华/锁定）：{@code discuss.moderate}（teacher 起）。</li>
 * </ul>
 *
 * <p>分类（阶段19，2 字分类 + 3 分组）：
 * 公告与反馈 notice/bug、学习交流 help/algo/review/share、自由讨论 chat。</p>
 *
 * <p>分类绑定规则（阶段19）：</p>
 * <ul>
 *   <li>review（复盘）：<b>必须</b>关联比赛（contestId）；</li>
 *   <li>help（求助）：可选关联题目（problemId）；</li>
 *   <li>notice / bug / algo / share / chat：不绑定（传入绑定会被清空）。</li>
 * </ul>
 * 缺失必填绑定或绑定的题目/比赛不存在 → 400（{@link IllegalArgumentException}），不再触发外键 500。
 *
 * <p><b>门面（facade）</b>：本类保留帖子 CRUD（list / get / create / update / delete）与版主操作（moderate）；
 * 可见性判定、VO 组装、批量加载、分类/绑定规范化已迁至 {@link DiscussionSupport}，
 * 回复读写已迁至 {@link DiscussionReplyService}。本类公有方法签名一字不变，
 * 供既有调用方（DiscussionController 等）零改动使用。</p>
 */
@Service
public class DiscussionService {

    private final DiscussionMapper discussionMapper;
    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final DiscussionSupport support;
    private final DiscussionReplyService replyService;
    private final ContentVersionService versionService;
    private final PageViewService pageViewService;
    /** OI 赛中盲测判定 */
    private final OiContestGuard oiContestGuard;

    public DiscussionService(DiscussionMapper discussionMapper,
                             DiscussionSupport support,
                             DiscussionReplyService replyService,
                             ContentVersionService versionService,
                             PageViewService pageViewService,
                             OiContestGuard oiContestGuard,
                          com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.discussionMapper = discussionMapper;
        this.support = support;
        this.replyService = replyService;
        this.versionService = versionService;
        this.pageViewService = pageViewService;
        this.oiContestGuard = oiContestGuard;
    }

    // ------------------------------------------------------------------
    // 公开读
    // ------------------------------------------------------------------

    /**
     * 公开分页列表：未软删；可按 category / problemId / contestId / keyword / featured 过滤。
     *
     * <p>排序 {@code sort}：{@code latest}（默认，按发帖时间倒序）/ {@code last_reply}（按最后回复时间倒序，
     * 无回复按发帖时间兜底）/ {@code most_replies}（回复数倒序）/ {@code most_views}（浏览量倒序）/
     * {@code most_likes}（点赞数倒序）。{@code pinnedFirst=true} 时置顶帖始终排在最前。</p>
     */
    public DiscussionPageVO list(long page, long size, String category, Long problemId,
                                 Long contestId, String keyword, Boolean featured, String sort,
                                 boolean pinnedFirst) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        // 讨论封存：非 staff 用户在比赛未结束期间不给看（教师/管理员放行）
        if (problemId != null && oiContestGuard.shouldHideSolutionsAndDiscussions(problemId)) {
            DiscussionPageVO empty = new DiscussionPageVO();
            empty.setTotal(0);
            empty.setPage(p);
            empty.setSize(s);
            return empty;
        }
        if (problemId != null && oiContestGuard.isBlindForProblem(problemId)) {
            DiscussionPageVO empty = new DiscussionPageVO();
            empty.setTotal(0);
            empty.setPage(p);
            empty.setSize(s);
            return empty;
        }

        LambdaQueryWrapper<Discussion> qw = new LambdaQueryWrapper<>();
        qw.eq(Discussion::getDeleted, false);
        // 全局列表（未指定 problemId）也要排除「未结束比赛」里的题目（staff 放行）
        if (problemId == null && oiContestGuard.shouldBlind()) {
            qw.and(w -> w.isNull(Discussion::getProblemId)
                    .or()
                    .notInSql(Discussion::getProblemId,
                            "SELECT DISTINCT cp.problem_id FROM contest_problem cp "
                                    + "JOIN contest c ON c.id = cp.contest_id "
                                    + "WHERE c.deleted = false AND (c.end_at IS NULL OR c.end_at > now()) AND " + oiContestGuard.unfinishedForViewer("c")));
        }
        if (category != null && !category.isBlank()) {
            qw.eq(Discussion::getCategory, category.trim().toLowerCase());
        }
        if (problemId != null) {
            qw.eq(Discussion::getProblemId, problemId);
        }
        if (contestId != null) {
            qw.eq(Discussion::getContestId, contestId);
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.apply("lower(title) LIKE lower({0})", "%" + keyword.trim() + "%");
        }
        if (featured != null) {
            qw.eq(Discussion::getFeatured, featured);
        }
        // 排序表达式含子查询，不能用 OrderItem（MP 会剥掉列名中的空格/等号），走 last 拼 ORDER BY。
        StringBuilder orderSql = new StringBuilder();
        if (pinnedFirst) {
            orderSql.append("pinned DESC, ");
        }
        String sortKey = sort == null ? "" : sort.trim().toLowerCase();
        switch (sortKey) {
            case "last_reply" -> orderSql.append(
                    "COALESCE((SELECT MAX(r.created_at) FROM discussion_reply r "
                            + "WHERE r.discussion_id = discussion.id AND r.deleted = false), discussion.created_at) DESC, ");
            case "most_replies" -> orderSql.append(
                    "(SELECT COUNT(*) FROM discussion_reply r "
                            + "WHERE r.discussion_id = discussion.id AND r.deleted = false) DESC, ");
            case "most_views" -> orderSql.append("views DESC, ");
            case "most_likes" -> orderSql.append(
                    "(SELECT COUNT(*) FROM reaction rc "
                            + "WHERE rc.target_type = 'discussion' AND rc.target_id = discussion.id) DESC, ");
            default -> { /* latest：按发帖时间倒序 */ }
        }
        orderSql.append("created_at DESC, id DESC");
        qw.last("ORDER BY " + orderSql);
        Page<Discussion> result = discussionMapper.selectPage(new Page<>(p, s), qw);

        List<Discussion> records = result.getRecords();
        Map<Long, String> names = support.loadAuthorNames(records.stream().map(Discussion::getAuthorId).toList());
        Map<Long, Long> replyCounts = support.loadReplyCounts(records.stream().map(Discussion::getId).toList());
        Map<Long, OffsetDateTime> lastReplyTimes = support.loadLastReplyTimes(records.stream().map(Discussion::getId).toList());
        // 批量取关联题目/比赛信息（避免 N+1）
        Map<Long, Problem> problems = support.loadProblems(records.stream().map(Discussion::getProblemId).toList());
        Map<Long, Contest> contests = support.loadContests(records.stream().map(Discussion::getContestId).toList());

        DiscussionPageVO vo = new DiscussionPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (Discussion d : records) {
            DiscussionListItemVO item = support.toListItem(d, names.get(d.getAuthorId()),
                    replyCounts.getOrDefault(d.getId(), 0L),
                    d.getProblemId() == null ? null : problems.get(d.getProblemId()),
                    d.getContestId() == null ? null : contests.get(d.getContestId()));
            item.setLastReplyAt(lastReplyTimes.get(d.getId()));
            vo.getItems().add(item);
        }
        return vo;
    }

    /** 公开详情：未软删可见；浏览量原子 +1 后返回帖子 + 回复列表（按根回复分页）。 */
    @Transactional
    public DiscussionDetailVO get(Long id, long page, long size, boolean desc) {
        support.requireVisible(id);
        if (pageViewService.touch("discussion", id)) {
            discussionMapper.update(null, new LambdaUpdateWrapper<Discussion>()
                    .eq(Discussion::getId, id)
                    .setSql("views = views + 1"));
        }
        return support.buildDetail(discussionMapper.selectById(id), page, size, desc);
    }

    // ------------------------------------------------------------------
    // 写操作
    // ------------------------------------------------------------------

    /** 发帖（discuss.post）。 */
    @Audit(action = "discuss.create", targetType = "discussion")
    @Transactional
    public DiscussionDetailVO create(DiscussionCreateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.DISCUSS_POST, "请登录后发帖");
        MuteGuard.check(cu.id(), MuteScope.POST);
        RateLimitGuard.check(cu.id(), RateScope.POST);

        String title = DiscussionSupport.trim(req == null ? null : req.getTitle());
        if (title.isEmpty()) {
            throw new IllegalArgumentException("标题不能为空");
        }
        if (title.length() > DiscussionSupport.MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("标题不能超过 " + DiscussionSupport.MAX_TITLE_LENGTH + " 字符");
        }
        String content = req == null ? null : req.getContent();
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("正文不能为空");
        }
        if (content.length() > DiscussionSupport.MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("正文过长");
        }

        ContentLimitService.check(LimitSettings.DISCUSSION_TITLE, title);
        ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, content);

        title = SensitiveGuard.check(cu.id(), MuteScope.POST, title);
        content = SensitiveGuard.check(cu.id(), MuteScope.POST, content);

        String category = DiscussionSupport.normalizeCategory(req.getCategory());
        DiscussionSupport.Binding binding =
                support.normalizeBinding(category, req.getProblemId(), req.getContestId());

        Discussion d = new Discussion();
        d.setTitle(title);
        d.setContent(content);
        d.setCategory(category);
        d.setProblemId(binding.problemId());
        d.setContestId(binding.contestId());
        d.setAuthorId(cu.id());
        d.setPinned(false);
        d.setFeatured(false);
        d.setLocked(false);
        d.setViews(0);
        d.setDeleted(false);
        discussionMapper.insert(d);
        return support.buildDetail(discussionMapper.selectById(d.getId()), 1, 20);
    }

    /** 编辑帖子（作者 或 discuss.moderate）。 */
    @Audit(action = "discuss.update", targetType = "discussion", idArg = 0)
    @Transactional
    public DiscussionDetailVO update(Long id, DiscussionUpdateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        Discussion d = support.requireEditable(id, cu);
        // 补丁A：作者编辑自己的帖子同样受禁言约束（版主审核编辑不受限）
        if (d.getAuthorId() != null && d.getAuthorId().equals(cu.id())) {
            MuteGuard.check(cu.id(), MuteScope.POST);
        }
        AuditContext.before(d);
        // 版本留档：存「编辑前」的上一版
        versionService.record(ContentTypes.DISCUSSION, id, d.getTitle(), d.getContent(),
                ContentActions.EDIT, cu.id());

        if (req.getTitle() != null) {
            String title = DiscussionSupport.trim(req.getTitle());
            if (title.isEmpty()) {
                throw new IllegalArgumentException("标题不能为空");
            }
            if (title.length() > DiscussionSupport.MAX_TITLE_LENGTH) {
                throw new IllegalArgumentException("标题不能超过 " + DiscussionSupport.MAX_TITLE_LENGTH + " 字符");
            }
            d.setTitle(title);
        }
        if (req.getContent() != null) {
            if (req.getContent().isBlank()) {
                throw new IllegalArgumentException("正文不能为空");
            }
            d.setContent(req.getContent());
        }

        // 合并新的分类 + 绑定后统一按规则校验/规范化（problemId/contestId 传 0 表示解除关联）
        String category = req.getCategory() != null
                ? DiscussionSupport.normalizeCategory(req.getCategory()) : d.getCategory();
        Long problemId = req.getProblemId() != null
                ? DiscussionSupport.normalizeId(req.getProblemId()) : d.getProblemId();
        Long contestId = req.getContestId() != null
                ? DiscussionSupport.normalizeId(req.getContestId()) : d.getContestId();
        DiscussionSupport.Binding binding = support.normalizeBinding(category, problemId, contestId);

        d.setCategory(category);
        d.setProblemId(binding.problemId());
        d.setContestId(binding.contestId());
        ContentLimitService.check(LimitSettings.DISCUSSION_TITLE, d.getTitle());
        ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, d.getContent());
        d.setTitle(SensitiveGuard.check(cu.id(), MuteScope.POST, d.getTitle()));
        d.setContent(SensitiveGuard.check(cu.id(), MuteScope.POST, d.getContent()));
        d.setUpdatedAt(OffsetDateTime.now());
        discussionMapper.updateById(d);
        return support.buildDetail(d, 1, 20);
    }

    /** 删除帖子（作者 或 discuss.moderate；软删）。 */
    @Audit(action = "discuss.delete", targetType = "discussion", idArg = 0)
    @Transactional
    public void delete(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Discussion d = support.requireEditable(id, cu);
        AuditContext.before(d);
        // 版本留档：存「删除前」的内容
        versionService.record(ContentTypes.DISCUSSION, id, d.getTitle(), d.getContent(),
                ContentActions.DELETE, cu.id());
        d.setDeleted(true);
        d.setUpdatedAt(OffsetDateTime.now());
        discussionMapper.updateById(d);
    }

    // ------------------------------------------------------------------
    // 版本历史
    // ------------------------------------------------------------------

    /** 历史版本列表（作者本人 或 讨论版主）。 */
    public List<ContentVersionVO> versions(Long id) {
        requireVersionView(id);
        return support.maskOperatorNames(versionService.list(ContentTypes.DISCUSSION, id));
    }

    /** 查看某历史版本正文（作者本人 或 讨论版主）。 */
    public ContentVersionVO version(Long id, int versionNo) {
        requireVersionView(id);
        ContentVersionVO vo = versionService.get(ContentTypes.DISCUSSION, id, versionNo);
        if (vo == null) {
            throw new ResourceNotFoundException("历史版本不存在: v" + versionNo);
        }
        return support.maskOperatorName(vo);
    }

    /** 回滚到某历史版本（讨论版主）；回滚动作本身也留档，可再回滚；软删帖会被恢复显示。 */
    @Audit(action = "discuss.rollback", targetType = "discussion", idArg = 0)
    @Transactional
    public DiscussionDetailVO rollback(Long id, int versionNo) {
        CurrentUser cu = PermissionService.require(PermKeys.DISCUSS_MODERATE, "仅教师及以上可回滚讨论帖");
        Discussion d = discussionMapper.selectById(id);
        if (d == null) {
            throw new ResourceNotFoundException("帖子不存在: id=" + id);
        }
        requireModerateScope(cu, d.getAuthorId());
        ContentVersionVO target = versionService.get(ContentTypes.DISCUSSION, id, versionNo);
        if (target == null) {
            throw new ResourceNotFoundException("历史版本不存在: v" + versionNo);
        }
        AuditContext.before(d);
        versionService.record(ContentTypes.DISCUSSION, id, d.getTitle(), d.getContent(),
                ContentActions.ROLLBACK, cu.id());
        d.setTitle(target.getTitle());
        d.setContent(target.getContent());
        d.setDeleted(false);
        d.setUpdatedAt(OffsetDateTime.now());
        discussionMapper.updateById(d);
        return support.buildDetail(discussionMapper.selectById(id), 1, 20);
    }

    /** 版本查看权限：作者本人 或 讨论版主（已软删帖仅版主可见历史）。 */
    private void requireVersionView(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Discussion d = discussionMapper.selectById(id);
        if (d == null) {
            throw new ResourceNotFoundException("帖子不存在: id=" + id);
        }
        boolean mod = PermissionService.has(cu, PermKeys.DISCUSS_MODERATE)
                && campusScope.coversAuthor(cu, d.getAuthorId(), PermKeys.DISCUSS_MODERATE_SCHOOL);
        if (Boolean.TRUE.equals(d.getDeleted())) {
            if (!mod) {
                throw new ResourceNotFoundException("帖子不存在: id=" + id);
            }
            return;
        }
        boolean author = d.getAuthorId() != null && d.getAuthorId().equals(cu.id());
        if (!author && !mod) {
            throw new AccessDeniedException("无权查看该帖的历史版本");
        }
    }

    /** 校区级版主只能处理本校区学生的帖子（多校区改造 R6d）。 */
    private void requireModerateScope(CurrentUser cu, Long authorId) {
        if (!campusScope.coversAuthor(cu, authorId, PermKeys.DISCUSS_MODERATE_SCHOOL)) {
            throw new AccessDeniedException("无权处理其他校区学生的帖子");
        }
    }

    /** 版主操作（discuss.moderate）：置顶 / 精华 / 锁定。 */
    @Audit(action = "discuss.moderate", targetType = "discussion", idArg = 0)
    @Transactional
    public DiscussionDetailVO moderate(Long id, DiscussionModerateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.DISCUSS_MODERATE, "仅教师及以上可管理讨论帖");
        Discussion d = support.requireVisible(id);
        requireModerateScope(cu, d.getAuthorId());
        AuditContext.before(d);
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (req.getPinned() != null) {
            d.setPinned(req.getPinned());
        }
        if (req.getFeatured() != null) {
            d.setFeatured(req.getFeatured());
        }
        if (req.getLocked() != null) {
            d.setLocked(req.getLocked());
        }
        d.setUpdatedAt(OffsetDateTime.now());
        discussionMapper.updateById(d);
        return support.buildDetail(d, 1, 20);
    }

    // ------------------------------------------------------------------
    // 回复 / 互动（委托 DiscussionReplyService）
    // ------------------------------------------------------------------

    /** 回复（discuss.post）；锁定帖子禁止回复。 */
    @Transactional
    public DiscussionReplyVO createReply(Long id, DiscussionReplyRequest req) {
        return replyService.createReply(id, req);
    }

    /** 删除回复（回复作者 或 discuss.moderate；软删）。 */
    @Transactional
    public void deleteReply(Long id, Long replyId) {
        replyService.deleteReply(id, replyId);
    }

    /** 编辑回复（回复作者 或 discuss.moderate；版本留档）。 */
    @Transactional
    public DiscussionReplyVO updateReply(Long id, Long replyId, DiscussionReplyRequest req) {
        return replyService.updateReply(id, replyId, req);
    }

    /** 回复历史版本列表（回复作者 或 discuss.moderate）。 */
    public List<ContentVersionVO> replyVersions(Long id, Long replyId) {
        return replyService.versions(id, replyId);
    }

    /** 回复某历史版本正文（回复作者 或 discuss.moderate）。 */
    public ContentVersionVO replyVersion(Long id, Long replyId, int versionNo) {
        return replyService.version(id, replyId, versionNo);
    }

    /** 回滚回复（discuss.moderate）。 */
    @Transactional
    public DiscussionReplyVO replyRollback(Long id, Long replyId, int versionNo) {
        return replyService.rollback(id, replyId, versionNo);
    }
}
