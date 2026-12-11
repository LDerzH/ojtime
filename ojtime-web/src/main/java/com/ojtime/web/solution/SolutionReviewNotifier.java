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
    public record Pending(Long solutionId, Long authorId) {}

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
            Long sender = jdbc.queryForList("""
                    SELECT id FROM users WHERE is_system IS TRUE OR username = 'admin'
                    ORDER BY (is_system IS TRUE) DESC, id LIMIT 1
                    """, Long.class).stream().findFirst().orElse(null);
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
                        )
                    )
                    """, Long.class, sender, event.authorId(), PermKeys.SOLUTION_MODERATE);
            for (Long recipient : recipients) {
                try {
                    transaction.executeWithoutResult(status -> {
                        Long conversation = conversations.findOrCreateDirect(sender, recipient);
                        Message message = new Message();
                        message.setFromId(sender);
                        message.setToId(recipient);
                        message.setConversationId(conversation);
                        message.setContent("有新题解等待审核。"
                                + " [查看题解 #" + event.solutionId() + "](/solutions/" + event.solutionId() + ")"
                                + " · [打开审核列表](/solutions?review=1)");
                        messages.insert(message);
                        conversations.touch(conversation, message.getCreatedAt());
                    });
                } catch (RuntimeException e) {
                    log.warn("发送题解审核通知失败: solution={} recipient={}", event.solutionId(), recipient, e);
                }
            }
        } catch (RuntimeException e) {
            log.warn("查询题解审核通知接收人失败: solution={}", event.solutionId(), e);
        }
    }
}
