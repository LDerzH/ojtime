package com.ojtime.web.discussion;

import org.springframework.security.access.AccessDeniedException;
import com.ojtime.web.auth.CurrentUser;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.moderation.AccountReviewHistory;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.discussion.entity.DiscussionReply;
import com.ojtime.web.discussion.mapper.DiscussionReplyMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 回复审核队列（阶段211）。
 *
 * <p>流程：内容命中审核 → 存为 {@code pending}（默认不展示）→ 管理员在此复核。
 * 无论 AI 复审结果如何，内容都会留在此队列中供最终确认。</p>
 */
@Service
public class ReplyReviewService {

    private static final Logger log = LoggerFactory.getLogger(ReplyReviewService.class);

    private final DiscussionReplyMapper replyMapper;
    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final com.ojtime.web.notify.ReplyNotifier notifier;
    private final DiscussionSupport support;
    private final com.ojtime.web.discussion.mapper.DiscussionMapper discussionMapper;

    private final AccountReviewHistory reviewHistory;

    public ReplyReviewService(DiscussionReplyMapper replyMapper,
                              com.ojtime.web.notify.ReplyNotifier notifier,
                              DiscussionSupport support,
                              com.ojtime.web.discussion.mapper.DiscussionMapper discussionMapper,
                              AccountReviewHistory reviewHistory,
                          com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.replyMapper = replyMapper;
        this.notifier = notifier;
        this.support = support;
        this.discussionMapper = discussionMapper;
        this.reviewHistory = reviewHistory;
    }

    /**
     * 审核队列列表。
     *
     * @param status  pending / rejected / approved / all
     */
    public Map<String, Object> list(String status, long page, long size) {
        CurrentUser rvCu = PermissionService.requireAny(PermKeys.DISCUSS_MODERATE, PermKeys.DISCUSS_REVIEW_CAMPUS);
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<DiscussionReply> qw = new LambdaQueryWrapper<>();
        // 多校区改造 R6d：校区级审核人只看本校区学生的回复
        if (campusScope.needsCampusFilter(rvCu, PermKeys.DISCUSS_MODERATE_SCHOOL)) {
            Long own = campusScope.campusIdOf(rvCu);
            if (own != null) {
                qw.apply("author_id IN (SELECT id FROM users WHERE campus_id = {0})", own);
            }
        }
        qw.and(w -> w.eq(DiscussionReply::getDeleted, false)
                .or().eq(DiscussionReply::getReviewStatus, "rejected"));
        String st = status == null ? "pending" : status.trim().toLowerCase();
        if ("aiApproved".equalsIgnoreCase(st)) {
            // AI 复审放行的：已经 display，但仍需人工确认
            qw.eq(DiscussionReply::getReviewStatus, "approved")
                    .isNotNull(DiscussionReply::getAiReviewAllow);
        } else if (!"all".equals(st)) {
            qw.eq(DiscussionReply::getReviewStatus, st);
        } else {
            // 「全部」= 所有被审核过的内容（含 AI 放行、人工放行、驳回）
            qw.and(w -> w.isNotNull(DiscussionReply::getReviewLabel)
                    .or().eq(DiscussionReply::getReviewStatus, "rejected"));
        }
        qw.orderByDesc(DiscussionReply::getId);

        Page<DiscussionReply> result = replyMapper.selectPage(new Page<>(p, s), qw);
        List<Map<String, Object>> items = new ArrayList<>();
        List<Long> authorIds = result.getRecords().stream()
                .map(DiscussionReply::getAuthorId).filter(java.util.Objects::nonNull).distinct().toList();
        Map<Long, String> authorNames = authorIds.isEmpty()
                ? Map.of() : support.loadAuthorNames(authorIds);
        for (DiscussionReply r : result.getRecords()) {
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", r.getId());
            it.put("discussionId", r.getDiscussionId());
            it.put("content", r.getReviewedContent() == null ? r.getContent() : r.getReviewedContent());
            it.put("authorId", r.getAuthorId());
            it.put("authorName", authorNames.getOrDefault(r.getAuthorId(), "uid " + r.getAuthorId()));
            it.put("reviewStatus", r.getReviewStatus());
            it.put("reviewReason", r.getReviewReason());
            it.put("reviewLabel", r.getReviewLabel());
            it.put("reviewEngine", r.getReviewEngine());
            it.put("createdAt", r.getCreatedAt());
            it.put("reviewedAt", r.getReviewedAt());
            it.put("aiReviewAllow", r.getAiReviewAllow());
            it.put("aiReviewReason", r.getAiReviewReason());
            it.put("aiReviewedAt", r.getAiReviewedAt());
            items.add(it);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("items", items);
        res.put("total", result.getTotal());
        res.put("page", p);
        res.put("size", s);
        res.put("pendingCount", countByStatus("pending"));
        res.put("aiApprovedCount", countAiApproved());
        return res;
    }

    /** AI 复审放行、待人工确认的数量。 */
    public long countAiApproved() {
        LambdaQueryWrapper<DiscussionReply> qw = new LambdaQueryWrapper<>();
        qw.eq(DiscussionReply::getDeleted, false)
                .eq(DiscussionReply::getReviewStatus, "approved")
                .isNotNull(DiscussionReply::getAiReviewAllow);
        Long n = replyMapper.selectCount(qw);
        return n == null ? 0L : n;
    }

    /** 待审数量（后台角标）。 */
    public long countByStatus(String status) {
        LambdaQueryWrapper<DiscussionReply> qw = new LambdaQueryWrapper<>();
        qw.eq(DiscussionReply::getDeleted, false).eq(DiscussionReply::getReviewStatus, status);
        Long n = replyMapper.selectCount(qw);
        return n == null ? 0L : n;
    }

    /**
     * 作者是否已经发过同样内容的回复且被驳回（去空白后完全相同则视为同一内容）。
     *
     * <p>用于阻止用户把已被驳回的内容反复重发。</p>
     */
    public boolean hasRejectedSameContent(Long authorId, Long discussionId, String content) {
        if (authorId == null || content == null || content.isBlank()) {
            return false;
        }
        String norm = content.replaceAll("\\s+", "").trim();
        if (norm.isEmpty()) {
            return false;
        }
        LambdaQueryWrapper<DiscussionReply> qw = new LambdaQueryWrapper<>();
        qw.eq(DiscussionReply::getAuthorId, authorId)
                .eq(DiscussionReply::getDiscussionId, discussionId)
                .eq(DiscussionReply::getReviewStatus, "rejected")
                .orderByDesc(DiscussionReply::getId)
                .last("limit 20");
        List<DiscussionReply> rejected = replyMapper.selectList(qw);
        for (DiscussionReply r : rejected) {
            String saved = r.getReviewedContent() != null ? r.getReviewedContent() : r.getContent();
            String old = saved == null ? "" : saved.replaceAll("\\s+", "").trim();
            if (!old.isEmpty() && old.equals(norm)) {
                return true;
            }
        }
        return false;
    }

    /** 通过：内容对外显示，并站内信告知作者。 */
    @Transactional
    public void approve(Long replyId) {
        CurrentUser apCu = PermissionService.requireAny(PermKeys.DISCUSS_MODERATE, PermKeys.DISCUSS_REVIEW_CAMPUS);
        DiscussionReply r = requireReply(replyId);
        if (!campusScope.coversAuthor(apCu, r.getAuthorId(), PermKeys.DISCUSS_MODERATE_SCHOOL)) {
            throw new AccessDeniedException("无权审核其他校区学生的内容");
        }
        boolean wasPending = !"approved".equals(r.getReviewStatus());
        OffsetDateTime reviewedAt = OffsetDateTime.now();
        updateStatus(replyId, "approved", reviewedAt);
        reviewHistory.record(r.getAuthorId(), "reply", replyId, "approve", null, reviewedAt);
        log.info("审核通过: replyId={}", replyId);
        notifyAuthor(r, true);
        // 如果原本是待审状态（当时未发回复通知），现在补发
        if (wasPending) {
            notifyReplyTargets(r);
        }
    }

    /**
     * 驳回：内容不再对外显示，并站内信告知作者。
     *
     * <p>软删保留楼层（与作者自行删除同一口径）：该楼显示「该回复已删除」，
     * 其下子回复继续展示，不误伤别人的内容；公开正文置空，审核列表保留原文。</p>
     */
    @Transactional
    public void reject(Long replyId, String reason) {
        CurrentUser rjCu = PermissionService.requireAny(PermKeys.DISCUSS_MODERATE, PermKeys.DISCUSS_REVIEW_CAMPUS);
        String reviewReason = reason == null ? "" : reason.trim();
        if (reviewReason.isEmpty() || reviewReason.length() > 500) {
            throw new IllegalArgumentException("请填写 1 至 500 字的驳回原因");
        }
        DiscussionReply r = requireReply(replyId);
        if (!campusScope.coversAuthor(rjCu, r.getAuthorId(), PermKeys.DISCUSS_MODERATE_SCHOOL)) {
            throw new AccessDeniedException("无权审核其他校区学生的内容");
        }
        OffsetDateTime reviewedAt = OffsetDateTime.now();
        replyMapper.update(null, new LambdaUpdateWrapper<DiscussionReply>()
                .eq(DiscussionReply::getId, replyId)
                .set(DiscussionReply::getReviewStatus, "rejected")
                .set(DiscussionReply::getReviewReason, reviewReason)
                .set(DiscussionReply::getDeleted, true)
                .set(DiscussionReply::getReviewedContent, r.getContent())
                .set(DiscussionReply::getContent, null)
                .set(DiscussionReply::getReviewedAt, reviewedAt));
        reviewHistory.record(r.getAuthorId(), "reply", replyId, "reject", reviewReason, reviewedAt);
        log.info("审核驳回并删除: replyId={}", replyId);
        r.setReviewReason(reviewReason);
        notifyAuthor(r, false);
    }

    /** 站内信告知作者审核结果。 */
    private void notifyAuthor(DiscussionReply r, boolean passed) {
        if (r == null || r.getAuthorId() == null) {
            return;
        }
        String body = passed
                ? "同学你好：\n\n"
                + "你在讨论《#" + r.getDiscussionId() + "》下的回复已通过复核，现已正常展示，其他同学可以看到。\n\n"
                + "查看：[点此进入讨论](/discussions/" + r.getDiscussionId() + ")\n\n"
                + "—— OJTime 管理组"
                : "同学你好：\n\n"
                + "你在讨论《#" + r.getDiscussionId() + "》下发布的回复未通过复核，已被删除。\n\n"
                + "本次驳回原因：" + r.getReviewReason() + "\n\n"
                + "社区规范要求交流保持友善：请避免发布辱骂、人身攻击、色情低俗、广告引流等内容。"
                + "题目讨论、代码交流、学习心得都非常欢迎，也请用文明的方式表达。\n\n"
                + "如果你认为此次处理有误，可以在讨论区「问题反馈」帖中说明情况，我们会重新核查。\n\n"
                + "—— OJTime 管理组";
        notifier.notifySystem(r.getAuthorId(), body);
    }

    private static String excerpt(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 60 ? t.substring(0, 60) + "…" : t;
    }

    private DiscussionReply requireReply(Long replyId) {
        DiscussionReply r = replyMapper.selectOne(new LambdaQueryWrapper<DiscussionReply>()
                .eq(DiscussionReply::getId, replyId).last("FOR UPDATE"));
        if (r == null || Boolean.TRUE.equals(r.getDeleted())) {
            throw new IllegalArgumentException("回复不存在：id=" + replyId);
        }
        return r;
    }

    /** 保存 AI 复审结论（不论通过与否都记，供后台查看）。 */
    @Transactional
    public void applyAiOpinion(Long replyId, Boolean allow, String reason) {
        String r = reason == null ? null
                : (reason.length() > 500 ? reason.substring(0, 500) : reason);
        replyMapper.update(null, new LambdaUpdateWrapper<DiscussionReply>()
                .eq(DiscussionReply::getId, replyId)
                .set(DiscussionReply::getAiReviewAllow, allow)
                .set(DiscussionReply::getAiReviewReason, r)
                .set(DiscussionReply::getAiReviewedAt, OffsetDateTime.now()));
    }

    /** AI 复审通过时自动放出（内部调用，不校验权限），并站内信告知作者。 */
    @Transactional
    public void autoApprove(Long replyId, String label, String engine) {
        OffsetDateTime reviewedAt = OffsetDateTime.now();
        int updated = replyMapper.update(null, new LambdaUpdateWrapper<DiscussionReply>()
                .eq(DiscussionReply::getId, replyId)
                .eq(DiscussionReply::getReviewStatus, "pending")
                .set(DiscussionReply::getReviewStatus, "approved")
                .set(DiscussionReply::getReviewLabel, label)
                .set(DiscussionReply::getReviewEngine, engine)
                .set(DiscussionReply::getReviewedAt, reviewedAt));
        if (updated == 0) return;
        DiscussionReply saved = replyMapper.selectById(replyId);
        if (saved != null) reviewHistory.record(saved.getAuthorId(), "reply", replyId, "auto", null, reviewedAt);
        try {
            notifyAuthor(saved, true);
            // 补发当初因待审而跳过的「有人回复了你」通知
            notifyReplyTargets(saved);
        } catch (Exception e) {
            log.warn("AI 复审通过通知发送失败: {}", e.toString());
        }
    }

    /** 补发回复通知：主帖作者 + 被回复者（去重、排除自己）。 */
    private void notifyReplyTargets(DiscussionReply r) {
        if (r == null) {
            return;
        }
        try {
            var d = discussionMapper.selectById(r.getDiscussionId());
            if (d == null) {
                return;
            }
            Long parentAuthorId = null;
            if (r.getParentId() != null) {
                DiscussionReply parent = replyMapper.selectById(r.getParentId());
                if (parent != null) {
                    parentAuthorId = parent.getAuthorId();
                }
            }
            notifier.notifyReply("讨论", d.getTitle(), "/discussions/" + r.getDiscussionId(),
                    r.getContent(), r.getAuthorId(), d.getAuthorId(), parentAuthorId);
        } catch (Exception e) {
            log.warn("补发回复通知失败: {}", e.toString());
        }
    }

    private void updateStatus(Long replyId, String status, OffsetDateTime reviewedAt) {
        replyMapper.update(null, new LambdaUpdateWrapper<DiscussionReply>()
                .eq(DiscussionReply::getId, replyId)
                .set(DiscussionReply::getReviewStatus, status)
                .set(DiscussionReply::getReviewedAt, reviewedAt));
    }
}
