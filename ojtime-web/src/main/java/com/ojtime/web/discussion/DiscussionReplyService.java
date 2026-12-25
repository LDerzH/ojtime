package com.ojtime.web.discussion;

import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.cloud.AuditDispatcher;

import java.time.OffsetDateTime;
import com.ojtime.web.sensitive.SensitiveGuard;
import com.ojtime.web.spam.SpamGuardFacade;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.discussion.dto.DiscussionReplyRequest;
import com.ojtime.web.discussion.dto.DiscussionReplyVO;
import com.ojtime.web.discussion.entity.Discussion;
import com.ojtime.web.discussion.entity.DiscussionReply;
import com.ojtime.web.discussion.mapper.DiscussionReplyMapper;
import com.ojtime.web.message.mute.MuteGuard;
import com.ojtime.web.notify.ReplyNotifier;
import com.ojtime.web.ratelimit.RateLimitGuard;
import com.ojtime.web.ratelimit.RateScope;
import com.ojtime.web.message.mute.MuteScope;
import com.ojtime.web.version.ContentActions;
import com.ojtime.web.version.ContentTypes;
import com.ojtime.web.version.ContentVersionService;
import com.ojtime.web.version.dto.ContentVersionVO;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 讨论区「回复 / 互动」（自 {@link DiscussionService} 抽出）：回复的创建（含锁定帖禁回）
 * 与软删（回复作者本人 或 discuss.moderate）。
 *
 * <p>可见性判定、作者名批量查询等公共逻辑委托 {@link DiscussionSupport}；
 * 帖子 CRUD 编排仍在门面 {@link DiscussionService}。对外行为与抽出前一致。</p>
 */
@Service
public class DiscussionReplyService {

    private final DiscussionReplyMapper discussionReplyMapper;
    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final DiscussionSupport support;
    private final ContentVersionService versionService;
    private final ReplyNotifier replyNotifier;
    private final ReplyReviewService reviewService;

    /** AI 复审线程池（单线程即可，不阻塞发布）。 */
    private final java.util.concurrent.ExecutorService aiSecondOpinionExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "ai-second-opinion");
                t.setDaemon(true);
                return t;
            });

    public DiscussionReplyService(DiscussionReplyMapper discussionReplyMapper,
                                  DiscussionSupport support,
                                  ContentVersionService versionService,
                                  ReplyNotifier replyNotifier,
                                  ReplyReviewService reviewService,
                          com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.discussionReplyMapper = discussionReplyMapper;
        this.support = support;
        this.versionService = versionService;
        this.replyNotifier = replyNotifier;
        this.reviewService = reviewService;
    }

    /** 回复（discuss.post）；锁定帖子禁止回复。 */
    @Audit(action = "discuss.reply.create", targetType = "discussion", idArg = 0)
    @Transactional
    public DiscussionReplyVO createReply(Long id, DiscussionReplyRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.DISCUSS_POST, "请登录后回复");
        MuteGuard.check(cu.id(), MuteScope.POST);
        RateLimitGuard.check(cu.id(), RateScope.POST);
        Discussion d = support.requireVisible(id);
        if (Boolean.TRUE.equals(d.getLocked())) {
            throw new IllegalArgumentException("帖子已锁定，无法回复");
        }
        String content = req == null ? null : req.getContent();
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("回复内容不能为空");
        }
        if (content.length() > DiscussionSupport.MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("回复过长");
        }
        ContentLimitService.check(LimitSettings.DISCUSSION_REPLY, content);
        content = SensitiveGuard.check(cu.id(), MuteScope.POST, content);
        // 已被驳回过的相同内容不允许重发
        if (reviewService.hasRejectedSameContent(cu.id(), id, content)) {
            throw new IllegalArgumentException("该内容曾被驳回，请勿重复发送");
        }
        // 刷屏限流（纯行为判断：同人 → 同一帖 → 窗口内重复回复）
        SpamGuardFacade.check(cu.id(), MuteScope.POST, String.valueOf(id), content);
        // 内容审核（主方案阿里云，失败自动切 AI 助手）
        AuditDispatcher.Verdict verdict = AuditDispatcher.audit("discussion", cu.id(), content);
        boolean pendingReview = verdict != null && verdict.requiresReview();
        // 「回复某条回复」：校验 parentId 存在、属于本帖、未删除
        Long parentId = req.getParentId();
        Long parentAuthorId = null;
        if (parentId != null) {
            DiscussionReply parent = discussionReplyMapper.selectById(parentId);
            if (parent == null) {
                throw new ResourceNotFoundException("被回复的回复不存在: id=" + parentId);
            }
            if (!id.equals(parent.getDiscussionId())) {
                throw new IllegalArgumentException("被回复的回复不属于本帖");
            }
            if (Boolean.TRUE.equals(parent.getDeleted())) {
                throw new IllegalArgumentException("被回复的回复已删除");
            }
            parentAuthorId = parent.getAuthorId();
        }
        DiscussionReply r = new DiscussionReply();
        r.setDiscussionId(id);
        r.setContent(content);
        r.setAuthorId(cu.id());
        r.setParentId(parentId);
        r.setDeleted(false);
        if (pendingReview) {
            // 待复核内容先写入人工审核队列。
            r.setReviewStatus("pending");
            r.setReviewLabel(verdict.label());
            r.setReviewEngine(verdict.engine());
            r.setReviewedAt(OffsetDateTime.now());
        } else {
            r.setReviewStatus("approved");
        }
        discussionReplyMapper.insert(r);

        // 自动审核命中后异步复审。站外链接直接等待人工处理。
        if (pendingReview && !verdict.manualOnly()) {
            final Long replyId = r.getId();
            final String savedContent = content;
            final String hitLabel = verdict.label();
            final String hitEngine = verdict.engine();
            try {
                aiSecondOpinionExecutor.execute(() -> {
                    try {
                        var opinion = AuditDispatcher.aiSecondOpinion(savedContent, hitLabel);
                        // 不论结论如何都落库，后台可看到 AI 判断与理由
                        reviewService.applyAiOpinion(replyId, opinion.done() ? opinion.allow() : null,
                                opinion.reason());
                        if (opinion.done() && opinion.allow()) {
                            reviewService.autoApprove(replyId, hitLabel, hitEngine);
                        }
                    } catch (Exception e) {
                        // 复审异常：保持隐藏，仍留在人工队列
                    }
                });
            } catch (Exception e) {
                // 线程池拒绝等：保持隐藏
            }
        }

        // 回复站内信通知（全站）：主帖作者 + 被回复回复作者（去重、排除自己）；fail-open、提交后执行
        // 待审内容不触发通知，避免扩散
        if (!pendingReview) {
            replyNotifier.notifyReply("讨论", d.getTitle(), "/discussions/" + id, content,
                    cu.id(), d.getAuthorId(), parentAuthorId);
        }

        DiscussionReply saved = discussionReplyMapper.selectById(r.getId());
        DiscussionReplyVO vo = toVO(saved);
        // 告知前端：本内容进入审核（前端据此弹提示）
        vo.setPendingReview(pendingReview);
        return vo;
    }

    /** 组装回复 VO。 */
    private DiscussionReplyVO toVO(DiscussionReply saved) {
        DiscussionReplyVO vo = new DiscussionReplyVO();
        vo.setId(saved.getId());
        vo.setContent(saved.getContent());
        vo.setAuthorId(saved.getAuthorId());
        vo.setAuthorName(support.loadAuthorNames(List.of(saved.getAuthorId())).get(saved.getAuthorId()));
        vo.setCreatedAt(saved.getCreatedAt());
        // 审核状态（前端据此标记「审核中」）
        vo.setReviewStatus(saved.getReviewStatus());
        // 引用父回复信息（若 parentId 非空）
        support.applyParent(vo, saved.getParentId());
        return vo;
    }

    /**
     * 删除回复（回复作者 或 discuss.moderate；软删）。
     *
     * <p>软删<b>保留楼层</b>：记录仍在楼内，对外显示为「该回复已删除」，
     * 其下子回复继续展示、不会跟着消失；content 置空避免已删内容外流（原文在版本留档里）。</p>
     */
    @Audit(action = "discuss.reply.delete", targetType = "discussion_reply", idArg = 1)
    @Transactional
    public void deleteReply(Long id, Long replyId) {
        CurrentUser cu = AuthUtils.requireUser();
        DiscussionReply r = discussionReplyMapper.selectById(replyId);
        if (r == null || Boolean.TRUE.equals(r.getDeleted())
                || !id.equals(r.getDiscussionId())) {
            throw new ResourceNotFoundException("回复不存在: id=" + replyId);
        }
        if (!r.getAuthorId().equals(cu.id())
                && !(PermissionService.has(cu, PermKeys.DISCUSS_MODERATE)
                    && campusScope.coversAuthor(cu, r.getAuthorId(), PermKeys.DISCUSS_MODERATE_SCHOOL))) {
            throw new AccessDeniedException("无权删除该回复");
        }
        AuditContext.before(r);
        // 版本留档：存「删除前」的内容（回复无标题）
        versionService.record(ContentTypes.DISCUSSION_REPLY, replyId, null, r.getContent(),
                ContentActions.DELETE, cu.id());
        r.setDeleted(true);
        r.setContent(null);
        discussionReplyMapper.updateById(r);
    }

    /** 编辑回复（回复作者本人 或 discuss.moderate，含楼中楼）；版本留档编辑前内容。 */
    @Audit(action = "discuss.reply.update", targetType = "discussion_reply", idArg = 1)
    @Transactional
    public DiscussionReplyVO updateReply(Long id, Long replyId, DiscussionReplyRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        DiscussionReply r = discussionReplyMapper.selectById(replyId);
        if (r == null || Boolean.TRUE.equals(r.getDeleted())
                || !id.equals(r.getDiscussionId())) {
            throw new ResourceNotFoundException("回复不存在: id=" + replyId);
        }
        boolean author = r.getAuthorId() != null && r.getAuthorId().equals(cu.id());
        if (!author && !(PermissionService.has(cu, PermKeys.DISCUSS_MODERATE)
                && campusScope.coversAuthor(cu, r.getAuthorId(), PermKeys.DISCUSS_MODERATE_SCHOOL))) {
            throw new AccessDeniedException("无权编辑该回复");
        }
        // 补丁A：作者编辑自己的回复同样受禁言约束（版主审核编辑不受限）
        if (author) {
            MuteGuard.check(cu.id(), MuteScope.POST);
        }
        String content = req == null ? null : req.getContent();
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("回复内容不能为空");
        }
        if (content.length() > DiscussionSupport.MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("回复过长");
        }
        ContentLimitService.check(LimitSettings.DISCUSSION_REPLY, content);
        AuditContext.before(r);
        // 版本留档：存「编辑前」的上一版（回复无标题）
        versionService.record(ContentTypes.DISCUSSION_REPLY, replyId, null, r.getContent(),
                ContentActions.EDIT, cu.id());
        content = SensitiveGuard.check(cu.id(), MuteScope.POST, content);
        r.setContent(content);
        discussionReplyMapper.updateById(r);
        return toVO(discussionReplyMapper.selectById(replyId));
    }

    // ------------------------------------------------------------------
    // 版本历史（回复自身路径）
    // ------------------------------------------------------------------

    /** 历史版本列表（回复作者本人 或 讨论版主）。 */
    public List<ContentVersionVO> versions(Long discussionId, Long replyId) {
        requireVersionView(discussionId, replyId);
        return support.maskOperatorNames(versionService.list(ContentTypes.DISCUSSION_REPLY, replyId));
    }

    /** 查看某历史版本正文（回复作者本人 或 讨论版主）。 */
    public ContentVersionVO version(Long discussionId, Long replyId, int versionNo) {
        requireVersionView(discussionId, replyId);
        ContentVersionVO vo = versionService.get(ContentTypes.DISCUSSION_REPLY, replyId, versionNo);
        if (vo == null) {
            throw new ResourceNotFoundException("历史版本不存在: v" + versionNo);
        }
        return support.maskOperatorName(vo);
    }

    /** 回滚到某历史版本（讨论版主）；回滚动作本身也留档，可再回滚；软删回复会被恢复显示。 */
    @Audit(action = "discuss.reply.rollback", targetType = "discussion_reply", idArg = 1)
    @Transactional
    public DiscussionReplyVO rollback(Long discussionId, Long replyId, int versionNo) {
        CurrentUser cu = PermissionService.require(PermKeys.DISCUSS_MODERATE, "仅教师及以上可回滚回复");
        DiscussionReply r = discussionReplyMapper.selectById(replyId);
        if (r == null || !discussionId.equals(r.getDiscussionId())) {
            throw new ResourceNotFoundException("回复不存在: id=" + replyId);
        }
        if (!campusScope.coversAuthor(cu, r.getAuthorId(), PermKeys.DISCUSS_MODERATE_SCHOOL)) {
            throw new AccessDeniedException("无权处理其他校区学生的回复");
        }
        ContentVersionVO target = versionService.get(ContentTypes.DISCUSSION_REPLY, replyId, versionNo);
        if (target == null) {
            throw new ResourceNotFoundException("历史版本不存在: v" + versionNo);
        }
        AuditContext.before(r);
        versionService.record(ContentTypes.DISCUSSION_REPLY, replyId, null, r.getContent(),
                ContentActions.ROLLBACK, cu.id());
        r.setContent(target.getContent());
        r.setDeleted(false);
        discussionReplyMapper.updateById(r);
        return toVO(discussionReplyMapper.selectById(replyId));
    }

    /** 版本查看权限：回复作者本人 或 讨论版主（已软删回复仅版主可见历史）。 */
    private void requireVersionView(Long discussionId, Long replyId) {
        CurrentUser cu = AuthUtils.requireUser();
        DiscussionReply r = discussionReplyMapper.selectById(replyId);
        if (r == null || !discussionId.equals(r.getDiscussionId())) {
            throw new ResourceNotFoundException("回复不存在: id=" + replyId);
        }
        boolean mod = PermissionService.has(cu, PermKeys.DISCUSS_MODERATE);
        if (Boolean.TRUE.equals(r.getDeleted())) {
            if (!mod) {
                throw new ResourceNotFoundException("回复不存在: id=" + replyId);
            }
            return;
        }
        boolean author = r.getAuthorId() != null && r.getAuthorId().equals(cu.id());
        if (!author && !mod) {
            throw new AccessDeniedException("无权查看该回复的历史版本");
        }
    }
}
