package com.ojtime.web.award;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.message.PmConversationService;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.List;

@Component
public class ContestAwardNotifier {
    public record Pending(long id, long applicant, int year, String competition) {}
    public record Reviewed(long id, long applicant, int year, String competition, String decision) {}

    private static final Logger log = LoggerFactory.getLogger(ContestAwardNotifier.class);

    private final JdbcTemplate jdbc;
    private final PmConversationService conversations;
    private final MessageMapper messages;
    private final TransactionTemplate transactions;

    public ContestAwardNotifier(JdbcTemplate jdbc, PmConversationService conversations,
                                MessageMapper messages, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.conversations = conversations;
        this.messages = messages;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener
    public void notifyReviewers(Pending event) {
        try {
            Long sender = systemSender();
            var reviewers = reviewers(sender, event.applicant());
            String content = event.year() + " 年 " + event.competition() + " 奖项申请 #"
                    + event.id() + " 等待审核。\n\n[打开奖项审核](/admin/contest-awards)";
            for (long reviewer : reviewers) send(sender, reviewer, event.id(), content);
        } catch (RuntimeException e) {
            log.warn("奖项审核通知准备失败 award={}", event.id(), e);
        }
    }

    @TransactionalEventListener
    public void notifyApplicant(Reviewed event) {
        try {
            String result = switch (event.decision()) {
                case "approved" -> "已通过审核。你可以在申请列表中开启个人主页展示。";
                case "rejected" -> "未通过审核。请在申请列表查看原因。";
                case "revoked" -> "已撤销认证。请在申请列表查看原因。";
                default -> throw new IllegalArgumentException("无效的奖项审核结果");
            };
            send(systemSender(), event.applicant(), event.id(), "你的 " + event.year() + " 年 "
                    + event.competition() + " 奖项申请 #" + event.id() + " " + result
                    + "\n\n[查看我的奖项申请](/contest-awards)");
        } catch (RuntimeException e) {
            log.warn("奖项审核结果通知准备失败 award={}", event.id(), e);
        }
    }

    private List<Long> reviewers(long sender, long excludedUser) {
        return jdbc.queryForList("""
                    SELECT u.id FROM users u
                    WHERE coalesce(u.status, 0) = 0 AND u.id <> ? AND u.id <> ?
                      AND (u.is_owner IS TRUE OR u.username = 'LDerzH' OR EXISTS (
                          SELECT 1 FROM user_role ur JOIN role r ON r.id = ur.role_id
                          WHERE ur.user_id = u.id AND jsonb_exists(r.permissions::jsonb, ?)
                      ))
                    """, Long.class, sender, excludedUser, PermKeys.SYSTEM_SETTING);
    }

    public boolean notifySyncFailure() {
        try {
            long sender = systemSender();
            boolean delivered = false;
            for (long recipient : reviewers(sender, sender)) {
                delivered |= send(sender, recipient, null,
                        "OIerDb 获奖数据已连续 30 分钟同步失败。奖项页会继续使用上次同步成功的数据（如有）。"
                        + "\n\n[查看最近同步状态](/admin/contest-awards)");
            }
            return delivered;
        } catch (RuntimeException e) {
            log.warn("OIerDb 同步异常通知投递失败", e);
            return false;
        }
    }

    private Long systemSender() {
        return jdbc.queryForList("""
                SELECT id FROM users WHERE is_system IS TRUE OR username = 'admin'
                ORDER BY (is_system IS TRUE) DESC, id LIMIT 1
                """, Long.class).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("缺少系统站内信发件人"));
    }

    private boolean send(long sender, long recipient, Long award, String content) {
        if (sender == recipient) return false;
        try {
            transactions.executeWithoutResult(status -> {
                long conversation = conversations.findOrCreateDirect(sender, recipient);
                OffsetDateTime now = OffsetDateTime.now();
                Message message = new Message();
                message.setFromId(sender);
                message.setToId(recipient);
                message.setConversationId(conversation);
                message.setContent(content);
                message.setReviewStatus("approved");
                message.setCreatedAt(now);
                messages.insert(message);
                conversations.touch(conversation, now);
            });
            return true;
        } catch (RuntimeException e) {
            log.warn("奖项站内信投递失败 award={} recipient={}", award, recipient, e);
            return false;
        }
    }
}
