package com.ojtime.web.message;

import org.springframework.security.access.AccessDeniedException;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.live.LiveUpdates;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.moderation.AccountReviewHistory;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.cloud.AuditDispatcher;
import com.ojtime.web.cloud.CloudAuditSettings;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 私信内容审核（阶段212）。
 *
 * <p><b>送审范围</b>：由后台配置决定。按年级分场景——收件人年级（{@code audit.pm.toGrades}）
 * 或发件人年级（{@code audit.pm.fromGrades}）落在配置里才送审，两者任一命中即送。</p>
 *
 * <p><b>命中处理</b>：消息存为 {@code pending}，<b>收件人看不到</b>（仅发件人与管理员可见，
 * 与讨论回复同口径）；随后异步跑 AI 语义复审，AI 认为没问题就自动放出并补发通知。</p>
 *
 * <p><b>fail-open</b>：未配置 / 调用失败 / 额度用尽一律正常投递，绝不阻断学生发信。</p>
 */
@Service
public class PmAuditService {

    private static final Logger log = LoggerFactory.getLogger(PmAuditService.class);

    private static final ExecutorService EXEC = Executors.newFixedThreadPool(2, new java.util.concurrent.ThreadFactory() {
        private final AtomicInteger seq = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "pm-audit-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    });

    private final MessageMapper messageMapper;
    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final UserMapper userMapper;
    private final CloudAuditSettings settings;
    private final LiveUpdates live;

    private final AccountReviewHistory reviewHistory;
    private final TransactionTemplate transaction;

    public PmAuditService(MessageMapper messageMapper, UserMapper userMapper, CloudAuditSettings settings, LiveUpdates live,
                          AccountReviewHistory reviewHistory, PlatformTransactionManager transactionManager,
                          com.ojtime.web.clazz.CampusScope campusScope) {
        this.campusScope = campusScope;
        this.messageMapper = messageMapper;
        this.userMapper = userMapper;
        this.settings = settings;
        this.live = live;
        this.reviewHistory = reviewHistory;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * 判断这条私信是否属于送审范围。
     *
     * @param fromGradeId 发件人年级 id（可空）
     * @param toGradeId   收件人年级 id（可空）
     */
    public boolean inScope(Long fromGradeId, Long toGradeId) {
        try {
            if (!settings.enabled()) {
                return false;
            }
            if (!settings.scopeEnabled("pm")) {
                return false;
            }
            return settings.pmReviewByToGrade(toGradeId) || settings.pmReviewByFromGrade(fromGradeId);
        } catch (Exception e) {
            return false;
        }
    }

    /** 执行审核（同步，不抛异常）。命中返回 verdict，否则 null。 */
    public AuditDispatcher.Verdict audit(long uid, String content) {
        try {
            return AuditDispatcher.audit("pm", uid, content);
        } catch (Exception e) {
            log.warn("私信审核异常（fail-open）: {}", e.toString());
            return null;
        }
    }

    /** 命中后异步 AI 复审：认为没问题就自动放出并补投递通知。 */
    public void submitAiSecondOpinion(Long messageId, String content, AuditDispatcher.Verdict verdict, Runnable onRelease) {
        if (verdict.manualOnly()) return;
        String label = verdict.label();
        String engine = verdict.engine();
        try {
            EXEC.execute(() -> {
                try {
                    var opinion = AuditDispatcher.aiSecondOpinion(content, label);
                    Boolean released = transaction.execute(status -> {
                        applyAiOpinion(messageId, opinion.done() ? opinion.allow() : null, opinion.reason());
                        return opinion.done() && opinion.allow() && autoApprove(messageId, label, engine);
                    });
                    if (Boolean.TRUE.equals(released) && onRelease != null) {
                        try {
                            onRelease.run();
                        } catch (Exception ignore) {
                            // 补投递通知失败不影响放行
                        }
                    }
                } catch (Exception e) {
                    // 保持待审，等人工
                }
            });
        } catch (Exception e) {
            // 线程池拒绝等：保持待审
        }
    }

    /** 保存 AI 复审结论（不论通过与否都记，供后台查看）。 */
    private void applyAiOpinion(Long messageId, Boolean allow, String reason) {
        String r = reason == null ? null : (reason.length() > 500 ? reason.substring(0, 500) : reason);
        messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                .eq(Message::getId, messageId)
                .set(Message::getAiReviewAllow, allow)
                .set(Message::getAiReviewReason, r)
                .set(Message::getAiReviewedAt, OffsetDateTime.now()));
    }

    /** AI 复审通过时自动放出（内部调用，不校验权限）。 */
    private boolean autoApprove(Long messageId, String label, String engine) {
        OffsetDateTime reviewedAt = OffsetDateTime.now();
        int updated = messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                .eq(Message::getId, messageId)
                .eq(Message::getReviewStatus, "pending")
                .set(Message::getReviewStatus, "approved")
                .set(Message::getReviewLabel, label)
                .set(Message::getReviewEngine, engine)
                .set(Message::getReviewedAt, reviewedAt));
        if (updated == 0) return false;
        var message = messageMapper.selectById(messageId);
        if (message != null) {
            reviewHistory.record(message.getFromId(), "pm", messageId, "auto", null, reviewedAt);
            if (message.getToId() != null) live.changed(LiveUpdates.MESSAGES, List.of(message.getToId()));
        }
        return true;
    }

    // ------------------------------------------------------------------
    // 管理端
    // ------------------------------------------------------------------

    /** 复审队列列表。status: pending / rejected / approved / aiApproved / all */
    public Map<String, Object> list(String status, long page, long size) {
        CurrentUser pmCu = PermissionService.require(PermKeys.DISCUSS_MODERATE, "仅管理员可查看审核队列");
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<Message> qw = new LambdaQueryWrapper<>();
        // 多校区改造 R6d：校区级审核人只看本校区学生发出的私信
        if (campusScope.needsCampusFilter(pmCu, PermKeys.DISCUSS_MODERATE_SCHOOL)) {
            Long own = campusScope.campusIdOf(pmCu);
            if (own != null) {
                qw.apply("from_id IN (SELECT id FROM users WHERE campus_id = {0})", own);
            }
        }
        qw.isNull(Message::getDeletedAt);
        String st = status == null ? "pending" : status.trim().toLowerCase();
        if ("aiapproved".equals(st)) {
            qw.eq(Message::getReviewStatus, "approved").isNotNull(Message::getAiReviewAllow);
        } else if (!"all".equals(st)) {
            qw.eq(Message::getReviewStatus, st);
        } else {
            qw.and(w -> w.isNotNull(Message::getReviewLabel).or().isNotNull(Message::getReviewReason));
        }
        qw.orderByDesc(Message::getId);

        Page<Message> result = messageMapper.selectPage(new Page<>(p, s), qw);
        List<Map<String, Object>> items = new ArrayList<>();
        Map<Long, User> users = loadUsers(result.getRecords());
        for (Message m : result.getRecords()) {
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", m.getId());
            it.put("fromId", m.getFromId());
            it.put("fromName", name(users.get(m.getFromId())));
            it.put("toId", m.getToId());
            it.put("toName", name(users.get(m.getToId())));
            it.put("content", m.getContent());
            it.put("fileName", m.getFileName());
            it.put("reviewStatus", m.getReviewStatus());
            it.put("reviewReason", m.getReviewReason());
            it.put("reviewLabel", m.getReviewLabel());
            it.put("reviewEngine", m.getReviewEngine());
            it.put("createdAt", m.getCreatedAt());
            it.put("reviewedAt", m.getReviewedAt());
            it.put("aiReviewAllow", m.getAiReviewAllow());
            it.put("aiReviewReason", m.getAiReviewReason());
            it.put("aiReviewedAt", m.getAiReviewedAt());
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
        Long n = messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .isNull(Message::getDeletedAt)
                .eq(Message::getReviewStatus, "approved")
                .isNotNull(Message::getAiReviewAllow));
        return n == null ? 0L : n;
    }

    /** 待审数量（后台角标）。 */
    public long countByStatus(String status) {
        Long n = messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .isNull(Message::getDeletedAt)
                .eq(Message::getReviewStatus, status));
        return n == null ? 0L : n;
    }

    /** 通过：消息正常投递给收件人。 */
    @Transactional
    public void approve(Long messageId) {
        CurrentUser pmApCu = PermissionService.require(PermKeys.DISCUSS_MODERATE, "仅管理员可审核私信");
        Message m = requireMessage(messageId);
        if (!campusScope.coversAuthor(pmApCu, m.getFromId(), PermKeys.DISCUSS_MODERATE_SCHOOL)) {
            throw new AccessDeniedException("无权审核其他校区学生的私信");
        }
        OffsetDateTime reviewedAt = OffsetDateTime.now();
        messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                .eq(Message::getId, messageId)
                .set(Message::getReviewStatus, "approved")
                .set(Message::getReviewedAt, reviewedAt));
        reviewHistory.record(m.getFromId(), "pm", messageId, "approve", null, reviewedAt);
        log.info("私信审核通过: id={}", messageId);
        if (!"approved".equals(m.getReviewStatus())) {
            if (m.getToId() != null) live.changed(LiveUpdates.MESSAGES, List.of(m.getToId()));
            notifyAuthor(m, true);
        }
    }

    /**
     * 驳回：消息对收件人永远不可见（软删，正文保留在库中供追溯，但收件人读不到）。
     */
    @Transactional
    public void reject(Long messageId, String reason) {
        CurrentUser pmRjCu = PermissionService.require(PermKeys.DISCUSS_MODERATE, "仅管理员可审核私信");
        String reviewReason = reason == null ? "" : reason.trim();
        if (reviewReason.isEmpty() || reviewReason.length() > 500) {
            throw new IllegalArgumentException("请填写 1 至 500 字的驳回原因");
        }
        Message m = requireMessage(messageId);
        if (!campusScope.coversAuthor(pmRjCu, m.getFromId(), PermKeys.DISCUSS_MODERATE_SCHOOL)) {
            throw new AccessDeniedException("无权审核其他校区学生的私信");
        }
        OffsetDateTime reviewedAt = OffsetDateTime.now();
        messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                .eq(Message::getId, messageId)
                .set(Message::getReviewStatus, "rejected")
                .set(Message::getReviewReason, reviewReason)
                .set(Message::getReviewedAt, reviewedAt));
        reviewHistory.record(m.getFromId(), "pm", messageId, "reject", reviewReason, reviewedAt);
        log.info("私信审核驳回: id={}", messageId);
        m.setReviewReason(reviewReason);
        notifyAuthor(m, false);
    }

    /** 站内信告知发件人审核结果。 */
    private void notifyAuthor(Message m, boolean passed) {
        if (m == null || m.getFromId() == null) {
            return;
        }
        // 复用系统通知：以 1 号系统账号发一条私信给发件人
        try {
            Message sys = new Message();
            sys.setFromId(1L);
            sys.setToId(m.getFromId());
            sys.setReviewStatus("approved");
            sys.setContent(passed
                    ? "同学你好：\n\n你发出的一条私信此前被系统暂时拦截，经复核已确认没有问题，已正常送达对方。\n\n"
                    + "被暂时拦截通常是因为个别用词触发了机器判断，不影响你继续交流。\n\n—— OJTime 管理组"
                    : "同学你好：\n\n你发出的一条私信未通过内容复核，已被拦截，对方不会收到。\n\n"
                    + "本次驳回原因：" + m.getReviewReason() + "\n\n"
                    + "社区规范要求交流保持友善：请避免辱骂、人身攻击、色情低俗、广告引流等内容。"
                    + "讨论题目、交流学习都非常欢迎，也请用文明的方式表达。\n\n"
                    + "如果你认为此次处理有误，可以在讨论区「问题反馈」帖中说明情况，我们会重新核查。\n\n"
                    + "—— OJTime 管理组");
            if (m.getFromId().equals(1L)) {
                return;
            }
            messageMapper.insert(sys);
            live.changed(LiveUpdates.MESSAGES, List.of(sys.getToId()));
        } catch (Exception e) {
            log.warn("私信审核结果通知发送失败: {}", e.toString());
        }
    }

    private Message requireMessage(Long messageId) {
        Message m = messageMapper.selectOne(new LambdaQueryWrapper<Message>()
                .eq(Message::getId, messageId).last("FOR UPDATE"));
        if (m == null) {
            throw new IllegalArgumentException("私信不存在：id=" + messageId);
        }
        return m;
    }

    private Map<Long, User> loadUsers(List<Message> list) {
        java.util.Set<Long> ids = new java.util.LinkedHashSet<>();
        for (Message m : list) {
            if (m.getFromId() != null) {
                ids.add(m.getFromId());
            }
            if (m.getToId() != null) {
                ids.add(m.getToId());
            }
        }
        Map<Long, User> map = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        for (User u : userMapper.selectBatchIds(ids)) {
            map.put(u.getId(), u);
        }
        return map;
    }

    private static String name(User u) {
        return u == null ? "已注销用户" : u.getUsername();
    }
}
