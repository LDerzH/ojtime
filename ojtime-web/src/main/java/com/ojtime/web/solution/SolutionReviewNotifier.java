package com.ojtime.web.solution;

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

@Component
public class SolutionReviewNotifier {
    public record Pending(Long solutionId, Long authorId, int reviewRound) {}
    public record Rejected(Long solutionId, Long authorId, String reason) {}

    private static final Logger log = LoggerFactory.getLogger(SolutionReviewNotifier.class);
    private final JdbcTemplate jdbc;
    private final MessageMapper messages;
    private final PmConversationService conversations;
    private final TransactionTemplate transaction;

    public SolutionReviewNotifier(JdbcTemplate jdbc, MessageMapper messages, PmConversationService conversations,
                                  PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.messages = messages;
        this.conversations = conversations;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener
    public void deliver(Pending event) {
        try {
            Long sender = systemSender();
            if (sender == null) {
                log.warn("题解审核通知缺少系统发件人: solution={}", event.solutionId());
                return;
            }
            var recipients = jdbc.queryForList("""
                    SELECT u.id FROM users u
                    WHERE COALESCE(u.status, 0) = 0 AND u.id <> ? AND u.id <> ? AND (
                        u.is_owner IS TRUE OR u.username = 'LDerzH' OR EXISTS (
                            SELECT 1 FROM user_role ur JOIN role r ON r.id = ur.role_id
                            WHERE ur.user_id = u.id AND jsonb_exists(r.permissions::jsonb, ?)
                        ) AND (u.campus_id = (SELECT campus_id FROM users WHERE id = ?) OR EXISTS (
                            SELECT 1 FROM user_role ur JOIN role r ON r.id = ur.role_id
                            WHERE ur.user_id = u.id AND jsonb_exists(r.permissions::jsonb, ?)
                        ))
                    )
                    """, Long.class, sender, event.authorId(), PermKeys.SOLUTION_MODERATE,
                    event.authorId(), PermKeys.SOLUTION_MODERATE_SCHOOL);
            for (Long recipient : recipients) {
                send(sender, recipient, event.solutionId(), "有题解等待第 " + event.reviewRound() + " 轮审核。"
                        + " [查看题解 #" + event.solutionId() + "](/solutions/" + event.solutionId() + ")"
                        + " · [打开审核列表](/solutions?review=1)");
            }
        } catch (RuntimeException e) {
            log.warn("查询题解审核通知接收人失败: solution={}", event.solutionId(), e);
        }
    }
    @TransactionalEventListener
    public void deliverRejection(Rejected event) {
        try {
            Long sender = systemSender();
            if (sender == null || sender.equals(event.authorId())) return;
            // 驳回理由按纯文本引用，防止理由中的 Markdown 改变通知链接。
            String reason = event.reason().replaceAll("[\\r\\n]+", " ")
                    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    .replace("[", "&#91;").replace("]", "&#93;");
            send(sender, event.authorId(), event.solutionId(), "你的题解 #" + event.solutionId()
                    + " 已被驳回。\n\n驳回原因：" + reason
                    + "\n\n[修改后重新送审](/solutions/" + event.solutionId() + "?edit=1)");
        } catch (RuntimeException e) {
            log.warn("题解驳回通知失败: solution={}", event.solutionId(), e);
        }
    }

    private Long systemSender() {
        return jdbc.queryForList("""
                SELECT id FROM users WHERE is_system IS TRUE OR username = 'admin'
                ORDER BY (is_system IS TRUE) DESC, id LIMIT 1
                """, Long.class).stream().findFirst().orElse(null);
    }

    private void send(Long sender, Long recipient, Long solutionId, String body) {
        try {
            transaction.executeWithoutResult(status -> {
                Long conversation = conversations.findOrCreateDirect(sender, recipient);
                Message message = new Message();
                message.setFromId(sender);
                message.setToId(recipient);
                message.setConversationId(conversation);
                message.setContent(body);
                messages.insert(message);
                conversations.touch(conversation, message.getCreatedAt());
            });
        } catch (RuntimeException e) {
            log.warn("发送题解审核通知失败: solution={} recipient={}", solutionId, recipient, e);
        }
    }
}
