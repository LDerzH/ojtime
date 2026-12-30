package com.ojtime.web.discussion;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.discussion.dto.DiscussionDetailVO;
import com.ojtime.web.reaction.ReactionService;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.discussion.dto.DiscussionListItemVO;
import com.ojtime.web.discussion.dto.DiscussionReplyVO;
import com.ojtime.web.discussion.entity.Discussion;
import com.ojtime.web.discussion.entity.DiscussionReply;
import com.ojtime.web.discussion.mapper.DiscussionMapper;
import com.ojtime.web.discussion.mapper.DiscussionReplyMapper;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.version.dto.ContentVersionVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 讨论区「公共支撑」（自 {@link DiscussionService} 抽出）：可见性 / 可编辑性判定、
 * 详情与列表 VO 组装、批量取作者名 / 回复数 / 关联题目 / 关联比赛、分类与绑定规范化。
 *
 * <p>帖子 CRUD 编排仍在门面 {@link DiscussionService}，回复读写见
 * {@link DiscussionReplyService}。本类只读不写，对外行为与抽出前一致。</p>
 */
@Service
public class DiscussionSupport {

    /** 合法分类枚举（阶段19）。 */
    static final Set<String> CATEGORIES =
            Set.of("bug", "help", "algo", "review", "share", "chat");

    static final int MAX_TITLE_LENGTH = 255;
    static final int MAX_CONTENT_LENGTH = 65535;

    private final DiscussionMapper discussionMapper;
    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final DiscussionReplyMapper discussionReplyMapper;
    private final UserMapper userMapper;
    private final ProblemMapper problemMapper;
    private final ContestMapper contestMapper;
    private final ReactionService reactionService;

    /** 作者名按统一实名可见性规则生成的「展示名」（阶段55 口径，2026-10-07 接入讨论/题解）。 */
    private final RealnameMasker realnameMasker;

    public DiscussionSupport(DiscussionMapper discussionMapper,
                             DiscussionReplyMapper discussionReplyMapper,
                             UserMapper userMapper,
                             ProblemMapper problemMapper,
                             ContestMapper contestMapper,
                             ReactionService reactionService,
                             RealnameMasker realnameMasker,
                          com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.discussionMapper = discussionMapper;
        this.discussionReplyMapper = discussionReplyMapper;
        this.userMapper = userMapper;
        this.problemMapper = problemMapper;
        this.contestMapper = contestMapper;
        this.reactionService = reactionService;
        this.realnameMasker = realnameMasker;
    }

    /** 分类 + 绑定结果。 */
    record Binding(Long problemId, Long contestId) {
    }

    /** 取未软删帖子，不存在抛 404。 */
    Discussion requireVisible(Long id) {
        Discussion d = discussionMapper.selectById(id);
        if (d == null || Boolean.TRUE.equals(d.getDeleted())) {
            throw new ResourceNotFoundException("帖子不存在: id=" + id);
        }
        return d;
    }

    /** 取可编辑帖子：作者本人 或 discuss.moderate，否则 403。 */
    Discussion requireEditable(Long id, CurrentUser cu) {
        Discussion d = requireVisible(id);
        if (!d.getAuthorId().equals(cu.id())
                && !(PermissionService.has(cu, PermKeys.DISCUSS_MODERATE)
                    && campusScope.coversAuthor(cu, d.getAuthorId(), PermKeys.DISCUSS_MODERATE_SCHOOL))) {
            throw new AccessDeniedException("无权操作该帖子");
        }
        return d;
    }


    /** 当前访问者 id（未登录返回 null）。 */
    private static Long currentViewerId() {
        try {
            CurrentUser cu = AuthUtils.currentUser();
            return cu == null ? null : cu.id();
        } catch (Exception e) {
            return null;
        }
    }

    /** 当前访问者是否管理员/教师（可见待审内容）。 */
    private static boolean isModerator() {
        try {
            return PermissionService.has(PermKeys.DISCUSS_MODERATE)
                    || PermissionService.has(PermKeys.IDENTITY_ADMIN)
                    || PermissionService.has(PermKeys.IDENTITY_TEACHER);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 审核可见性过滤：待审 / 已驳回内容<b>对所有人隐藏</b>（含作者本人）。
     * 管理员可在审核队列查看全部。
     */
    private static void applyReviewVisibility(LambdaQueryWrapper<DiscussionReply> qw,
                                              Long viewerId, boolean canSeeHidden) {
        if (canSeeHidden) {
            return;
        }
        qw.eq(DiscussionReply::getReviewStatus, "approved");
    }

    /** 组装详情 VO（帖子 + 回复，不做浏览量自增）。
     * 回复按「根回复」分页：每页 {@code size} 条顶级回复 + 其所有子回复（楼中楼不拆分）。
     */
    DiscussionDetailVO buildDetail(Discussion d, long page, long size) {
        return buildDetail(d, page, size, false);
    }

    DiscussionDetailVO buildDetail(Discussion d, long page, long size, boolean desc) {
        Long id = d.getId();
        long pageNum = Math.max(1, page);
        long pageSize = Math.min(Math.max(1, size), 100);

        // 审核可见性：待审/驳回内容仅作者本人与管理员可见
        Long viewerId = currentViewerId();
        boolean canSeeHidden = isModerator();

        // 1. 统计根回复总数（顶级回复，parent_id 为空）
        LambdaQueryWrapper<DiscussionReply> countQw = new LambdaQueryWrapper<DiscussionReply>()
                .eq(DiscussionReply::getDiscussionId, id)
                .eq(DiscussionReply::getDeleted, false)
                .isNull(DiscussionReply::getParentId);
        applyReviewVisibility(countQw, viewerId, canSeeHidden);
        long total = discussionReplyMapper.selectCount(countQw);

        // 2. 分页取当前页的根回复
        LambdaQueryWrapper<DiscussionReply> pageQw = new LambdaQueryWrapper<DiscussionReply>()
                .eq(DiscussionReply::getDiscussionId, id)
                .eq(DiscussionReply::getDeleted, false)
                .isNull(DiscussionReply::getParentId)
                .orderBy(true, !desc, DiscussionReply::getCreatedAt)
                .orderBy(true, !desc, DiscussionReply::getId);
        applyReviewVisibility(pageQw, viewerId, canSeeHidden);
        Page<DiscussionReply> rootPage = discussionReplyMapper.selectPage(
                new Page<>(pageNum, pageSize, false), pageQw);
        List<DiscussionReply> rootReplies = rootPage.getRecords();

        // 空页（页码超出范围）直接返回空回复列表
        List<DiscussionReply> replies = List.of();
        if (!rootReplies.isEmpty()) {

        // 3. 收集当前页所有回复（根回复 + 所有后代回复），保持父子不拆分
        Set<Long> currentPageIds = new LinkedHashSet<>();
        Set<Long> frontierIds = new LinkedHashSet<>();
        for (DiscussionReply r : rootReplies) {
            currentPageIds.add(r.getId());
            frontierIds.add(r.getId());
        }
        // 逐层取子回复（楼中楼可以任意深，BFS 直到没有新子回复）
        while (!frontierIds.isEmpty()) {
            LambdaQueryWrapper<DiscussionReply> childQw = new LambdaQueryWrapper<DiscussionReply>()
                    .eq(DiscussionReply::getDiscussionId, id)
                    .eq(DiscussionReply::getDeleted, false)
                    .in(DiscussionReply::getParentId, frontierIds);
            applyReviewVisibility(childQw, viewerId, canSeeHidden);
            List<DiscussionReply> children = discussionReplyMapper.selectList(childQw);
            frontierIds.clear();
            for (DiscussionReply child : children) {
                if (!currentPageIds.contains(child.getId())) {
                    currentPageIds.add(child.getId());
                    frontierIds.add(child.getId());
                }
            }
        }

        // 4. 加载当前页全部回复（按创建时间 + id 排序，与前端一致）
        replies = discussionReplyMapper.selectList(
                new LambdaQueryWrapper<DiscussionReply>()
                        .in(DiscussionReply::getId, currentPageIds)
                        .orderByAsc(DiscussionReply::getCreatedAt)
                        .orderByAsc(DiscussionReply::getId));
        if (desc) {
            // 根楼层沿用数据库分页顺序，楼中楼仍按发言先后排列。
            List<DiscussionReply> ordered = new ArrayList<>(rootReplies);
            for (DiscussionReply reply : replies) {
                if (reply.getParentId() != null) ordered.add(reply);
            }
            replies = ordered;
        }
        }

        Set<Long> uids = new LinkedHashSet<>();
        uids.add(d.getAuthorId());
        replies.forEach(r -> uids.add(r.getAuthorId()));
        // 批量取被引用的父回复（含已软删，供降级显示），避免 N+1
        Map<Long, DiscussionReply> parents = loadParentReplies(allAncestorIds(replies));
        parents.values().forEach(p -> uids.add(p.getAuthorId()));
        Map<Long, String> names = loadAuthorNames(new ArrayList<>(uids));

        DiscussionDetailVO vo = new DiscussionDetailVO();
        vo.setId(d.getId());
        vo.setTitle(d.getTitle());
        vo.setContent(d.getContent());
        vo.setCategory(d.getCategory());
        vo.setProblemId(d.getProblemId());
        if (d.getProblemId() != null) {
            Problem p = problemMapper.selectById(d.getProblemId());
            if (p != null && !Boolean.TRUE.equals(p.getDeleted())) {
                vo.setProblemPid(p.getPid());
                vo.setProblemTitle(p.getTitle());
            }
        }
        vo.setContestId(d.getContestId());
        if (d.getContestId() != null) {
            Contest c = contestMapper.selectById(d.getContestId());
            if (c != null && !Boolean.TRUE.equals(c.getDeleted())) {
                vo.setContestTitle(c.getTitle());
            }
        }
        vo.setAuthorId(d.getAuthorId());
        vo.setAuthorName(names.get(d.getAuthorId()));
        vo.setPinned(d.getPinned());
        vo.setFeatured(d.getFeatured());
        vo.setLocked(d.getLocked());
        vo.setViews(d.getViews());
        vo.setCreatedAt(d.getCreatedAt());
        vo.setUpdatedAt(d.getUpdatedAt());
        for (DiscussionReply r : replies) {
            DiscussionReplyVO rv = new DiscussionReplyVO();
            rv.setId(r.getId());
            rv.setContent(r.getContent());
            rv.setAuthorId(r.getAuthorId());
            rv.setAuthorName(names.get(r.getAuthorId()));
            rv.setCreatedAt(r.getCreatedAt());
            fillParent(rv, r.getParentId(), parents, names, true);
            vo.getReplies().add(rv);
        }
        vo.setLikeCount(reactionService.count(ReactionService.TYPE_DISCUSSION, d.getId()));
        com.ojtime.web.auth.CurrentUser cu2 = AuthUtils.currentUser();
        vo.setLikedByMe(reactionService.likedBy(ReactionService.TYPE_DISCUSSION, d.getId(), cu2 == null ? null : cu2.id()));
        vo.setTotal(total);
        vo.setPage(pageNum);
        vo.setSize(pageSize);
        return vo;
    }

    DiscussionListItemVO toListItem(Discussion d, String authorName, long replyCount,
                                    Problem problem, Contest contest) {
        DiscussionListItemVO vo = new DiscussionListItemVO();
        vo.setId(d.getId());
        vo.setTitle(d.getTitle());
        vo.setCategory(d.getCategory());
        vo.setProblemId(d.getProblemId());
        if (problem != null) {
            vo.setProblemPid(problem.getPid());
            vo.setProblemTitle(problem.getTitle());
        }
        vo.setContestId(d.getContestId());
        if (contest != null) {
            vo.setContestTitle(contest.getTitle());
        }
        vo.setAuthorId(d.getAuthorId());
        vo.setAuthorName(authorName);
        vo.setReplyCount(replyCount);
        vo.setPinned(d.getPinned());
        vo.setFeatured(d.getFeatured());
        vo.setLocked(d.getLocked());
        vo.setViews(d.getViews());
        vo.setCreatedAt(d.getCreatedAt());
        vo.setLikeCount(reactionService.count(ReactionService.TYPE_DISCUSSION, d.getId()));
        com.ojtime.web.auth.CurrentUser _cu = AuthUtils.currentUser();
        vo.setLikedByMe(reactionService.likedBy(ReactionService.TYPE_DISCUSSION, d.getId(), _cu == null ? null : _cu.id()));
        return vo;
    }

    /**
     * 解析「有效父回复」：沿 parentId 向上找到最近一条<b>未删除且属于本帖</b>的回复，
     * 中间被软删的层级计入 {@code hiddenChain}。父链顶端是删除状态时返回 null，
     * 由调用方把该回复提升为顶级显示（保留其 parentId，供前端显示「原回复已删除」）。
     */
    private static ParentResolution resolveParent(DiscussionReply r,
                                                  java.util.function.Function<Long, DiscussionReply> loader) {
        Long pid = r.getParentId();
        int hidden = 0;
        Set<Long> seen = new LinkedHashSet<>();
        while (pid != null && seen.add(pid)) {
            DiscussionReply p = loader.apply(pid);
            if (p == null || !Objects.equals(p.getDiscussionId(), r.getDiscussionId())) {
                break;
            }
            if (Boolean.TRUE.equals(p.getDeleted())) {
                hidden++;
                pid = p.getParentId();
                continue;
            }
            return new ParentResolution(p, hidden);
        }
        return new ParentResolution(null, hidden);
    }

    /** 父回复解析结果：{@code parent}=null 表示父链顶端已删除（该回复升为顶级）。 */
    record ParentResolution(DiscussionReply parent, int hiddenChain) {
    }

    /** 收集当前页回复的全部祖先 id（父链上所有节点），供后续父链解析使用。 */
    private List<Long> allAncestorIds(List<DiscussionReply> replies) {
        Map<Long, DiscussionReply> cache = new HashMap<>();
        for (DiscussionReply r : replies) {
            if (r.getId() != null) {
                cache.put(r.getId(), r);
            }
        }
        java.util.function.Function<Long, DiscussionReply> loader = pid -> {
            DiscussionReply c = cache.get(pid);
            if (c != null) {
                return c;
            }
            DiscussionReply p = discussionReplyMapper.selectById(pid);
            cache.put(pid, p);
            return p;
        };
        Set<Long> ids = new LinkedHashSet<>();
        for (DiscussionReply r : replies) {
            Long pid = r.getParentId();
            Set<Long> seen = new LinkedHashSet<>();
            while (pid != null && seen.add(pid)) {
                ids.add(pid);
                DiscussionReply p = loader.apply(pid);
                pid = p == null ? null : p.getParentId();
            }
        }
        return new ArrayList<>(ids);
    }

    /** 批量取被引用的父回复（含已软删，供降级显示），避免 N+1。 */
    Map<Long, DiscussionReply> loadParentReplies(Collection<Long> parentIds) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Long id : parentIds) {
            if (id != null) {
                ids.add(id);
            }
        }
        Map<Long, DiscussionReply> map = new HashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        for (DiscussionReply p : discussionReplyMapper.selectBatchIds(ids)) {
            map.put(p.getId(), p);
        }
        return map;
    }

    /**
     * 批量场景下填充父回复引用字段。
     *
     * <p>父回复被删除时：沿父链找到最近一条未删除的祖先，引用信息指向该祖先并置
     * {@code parentDeleted=true}；父链顶端已删除时只置标记、不带作者与摘要。</p>
     */
    void fillParent(DiscussionReplyVO vo, Long parentId, Map<Long, DiscussionReply> parents,
                    Map<Long, String> names, boolean forList) {
        vo.setParentId(parentId);
        if (parentId == null) {
            return;
        }
        boolean deletedChain = false;
        boolean brokenChain = false;
        int hidden = 0;
        Long cursor = parentId;
        Set<Long> seen = new LinkedHashSet<>();
        DiscussionReply hit = null;
        while (cursor != null && seen.add(cursor)) {
            DiscussionReply p = parents.get(cursor);
            if (p == null) {
                brokenChain = true;
                break;
            }
            if (Boolean.TRUE.equals(p.getDeleted())) {
                deletedChain = true;
                hidden++;
                cursor = p.getParentId();
                continue;
            }
            hit = p;
            break;
        }
        if (forList) {
            // 父链顶端被删（帖子没了/父被删）→ 该回复升为顶级显示
            vo.setParentDeleted(deletedChain && hit == null);
            vo.setParentChainHidden(hidden);
            vo.setParentBroken(brokenChain);
        }
        if (hit != null) {
            vo.setParentAuthorId(hit.getAuthorId());
            vo.setParentAuthorName(names.get(hit.getAuthorId()));
            vo.setParentExcerpt(excerpt(hit.getContent()));
        }
    }

    /** 单条填充父回复引用字段（创建 / 回滚后返回的 VO）。 */
    void applyParent(DiscussionReplyVO vo, Long parentId) {
        vo.setParentId(parentId);
        if (parentId == null) {
            return;
        }
        DiscussionReply p = discussionReplyMapper.selectById(parentId);
        if (p == null) {
            vo.setParentDeleted(true);
            return;
        }
        if (Boolean.TRUE.equals(p.getDeleted())) {
            vo.setParentDeleted(true);
            // 跳到最近一条未删除的祖先
            ParentResolution pr = resolveParent(p, id -> discussionReplyMapper.selectById(id));
            if (pr.parent() != null) {
                vo.setParentAuthorId(pr.parent().getAuthorId());
                vo.setParentAuthorName(loadAuthorNames(List.of(pr.parent().getAuthorId()))
                        .get(pr.parent().getAuthorId()));
                vo.setParentExcerpt(excerpt(pr.parent().getContent()));
            }
            return;
        }
        vo.setParentAuthorId(p.getAuthorId());
        vo.setParentAuthorName(loadAuthorNames(List.of(p.getAuthorId())).get(p.getAuthorId()));
        vo.setParentExcerpt(excerpt(p.getContent()));
    }

    /** 摘要：压平空白并截断至 80 字（超出补省略号）。 */
    static String excerpt(String content) {
        if (content == null) {
            return null;
        }
        String s = content.replaceAll("\\s+", " ").trim();
        return s.length() > 80 ? s.substring(0, 80) + "…" : s;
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

    /**
     * 把版本历史 VO 的 {@code operatorName} 按统一实名可见性规则改写为「展示名」
     * （讨论 / 回复模块；操作人只可能是作者本人或版主，展示名以查看者视角生成）。
     */
    List<ContentVersionVO> maskOperatorNames(List<ContentVersionVO> list) {
        if (list == null || list.isEmpty()) {
            return list;
        }
        Map<Long, String> names = loadAuthorNames(
                list.stream().map(ContentVersionVO::getOperatorId).toList());
        for (ContentVersionVO v : list) {
            if (v.getOperatorId() != null) {
                v.setOperatorName(names.get(v.getOperatorId()));
            }
        }
        return list;
    }

    /** 单条版本 VO 的 {@code operatorName} 按规则改写为展示名。 */
    ContentVersionVO maskOperatorName(ContentVersionVO v) {
        if (v == null) {
            return null;
        }
        maskOperatorNames(List.of(v));
        return v;
    }

    /** 批量取回复数（未软删）。 */
    Map<Long, Long> loadReplyCounts(List<Long> discussionIds) {
        Map<Long, Long> counts = new HashMap<>();
        List<Long> ids = discussionIds.stream().filter(Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return counts;
        }
        for (Map<String, Object> row : discussionReplyMapper.countByDiscussionIds(ids)) {
            Object did = row.get("discussion_id");
            Object cnt = row.get("cnt");
            if (did instanceof Number n && cnt instanceof Number c) {
                counts.put(n.longValue(), c.longValue());
            }
        }
        return counts;
    }

    /** 批量取最后回复时间（未软删）；无回复的帖子不在 map 中。 */
    Map<Long, OffsetDateTime> loadLastReplyTimes(List<Long> discussionIds) {
        Map<Long, OffsetDateTime> times = new HashMap<>();
        List<Long> ids = discussionIds.stream().filter(Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return times;
        }
        for (Map<String, Object> row : discussionReplyMapper.lastReplyTimes(ids)) {
            Object did = row.get("discussion_id");
            Object at = row.get("last_at");
            if (did instanceof Number n && at != null) {
                OffsetDateTime t = null;
                if (at instanceof OffsetDateTime o) {
                    t = o;
                } else if (at instanceof java.sql.Timestamp ts) {
                    t = ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
                } else if (at instanceof java.time.LocalDateTime ldt) {
                    t = ldt.atOffset(java.time.ZoneOffset.UTC);
                }
                if (t != null) {
                    times.put(n.longValue(), t);
                }
            }
        }
        return times;
    }

    /** 批量取题目（过滤软删），列表页避免 N+1。 */
    Map<Long, Problem> loadProblems(Collection<Long> problemIds) {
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

    /** 批量取比赛（过滤软删），列表页避免 N+1。 */
    Map<Long, Contest> loadContests(Collection<Long> contestIds) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Long id : contestIds) {
            if (id != null) {
                ids.add(id);
            }
        }
        Map<Long, Contest> map = new HashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        for (Contest c : contestMapper.selectBatchIds(ids)) {
            if (!Boolean.TRUE.equals(c.getDeleted())) {
                map.put(c.getId(), c);
            }
        }
        return map;
    }

    static String normalizeCategory(String category) {
        String c = trim(category).toLowerCase();
        if (c.isEmpty()) {
            return "chat";
        }
        if (!CATEGORIES.contains(c)) {
            throw new IllegalArgumentException("非法分类: " + category
                    + "（可选 bug/help/algo/review/share/chat）");
        }
        return c;
    }

    /** 非正数视为「未绑定」。 */
    static Long normalizeId(Long id) {
        if (id == null || id <= 0L) {
            return null;
        }
        return id;
    }

    /**
     * 按分类强制/清理绑定，并校验绑定的题目/比赛存在（不存在 → 400）。
     *
     * @return 规范化后的绑定（problemId / contestId 均可空）
     */
    Binding normalizeBinding(String category, Long problemId, Long contestId) {
        Long pid = normalizeId(problemId);
        Long cid = normalizeId(contestId);
        switch (category) {
            case "review" -> {
                if (cid == null) {
                    throw new IllegalArgumentException("分类为「复盘」时必须关联比赛");
                }
                requireContestExists(cid);
                pid = null;
            }
            case "help" -> {
                if (pid != null) {
                    requireProblemExists(pid);
                }
                cid = null;
            }
            default -> { // notice / bug / algo / share / chat
                pid = null;
                cid = null;
            }
        }
        return new Binding(pid, cid);
    }

    private void requireProblemExists(Long id) {
        Problem p = problemMapper.selectById(id);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            throw new IllegalArgumentException("关联题目不存在：id=" + id);
        }
    }

    private void requireContestExists(Long id) {
        Contest c = contestMapper.selectById(id);
        if (c == null || Boolean.TRUE.equals(c.getDeleted())) {
            throw new IllegalArgumentException("关联比赛不存在：id=" + id);
        }
    }

    static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
