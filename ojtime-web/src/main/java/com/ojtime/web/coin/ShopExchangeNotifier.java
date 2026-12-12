package com.ojtime.web.coin;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.message.PmConversationService;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.role.UserRoleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;

@Component
public class ShopExchangeNotifier {
    public record PendingOrder(Long orderId, Long studentId, String goods, int quantity) {}

    private static final Logger log = LoggerFactory.getLogger(ShopExchangeNotifier.class);
    private static final long SYSTEM_USER_ID = 1L;

    private final JdbcTemplate jdbc;
    private final UserMapper users;
    private final UserRoleService roles;
    private final RolePermissionResolver permissions;
    private final PmConversationService conversations;
    private final MessageMapper messages;
    private final TransactionTemplate transactions;

    public ShopExchangeNotifier(JdbcTemplate jdbc, UserMapper users, UserRoleService roles,
                                RolePermissionResolver permissions, PmConversationService conversations,
                                MessageMapper messages, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.users = users;
        this.roles = roles;
        this.permissions = permissions;
        this.conversations = conversations;
        this.messages = messages;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener
    public void notifyTeachers(PendingOrder order) {
        try {
            var staff = roles.staffUserIds();
            if (staff.contains(order.studentId())) return;
            var recipients = jdbc.queryForList("""
                    SELECT DISTINCT teacher.id
                    FROM clazz_member student
                    JOIN clazz c ON c.id = student.clazz_id AND NOT c.deleted
                    JOIN LATERAL (
                        SELECT c.owner_id AS user_id
                        UNION
                        SELECT user_id FROM clazz_member WHERE clazz_id = c.id
                    ) members ON true
                    JOIN users teacher ON teacher.id = members.user_id
                    WHERE student.user_id = ? AND teacher.id <> ? AND coalesce(teacher.status, 0) = 0
                    ORDER BY teacher.id
                    """, Long.class, order.studentId(), SYSTEM_USER_ID).stream().filter(staff::contains).toList();
            if (recipients.isEmpty()) return;
            var student = users.selectById(order.studentId());
            if (student == null) return;

            String studentName = student.getRealname() == null || student.getRealname().isBlank()
                    ? student.getUsername() : student.getRealname() + "（" + student.getUsername() + "）";
            String body = "你的学生 " + plain(studentName) + " 提交了哇点兑换申请。\n\n"
                    + "商品：" + plain(order.goods()) + " × " + order.quantity()
                    + "\n\n订单 #" + order.orderId() + "，等待处理。";
            for (Long recipient : recipients) {
                try {
                    boolean canManage = permissions.effectivePermissions(recipient, null).contains(PermKeys.COIN_MANAGE);
                    String notice = canManage ? body + "\n\n[打开订单管理](/admin/goods?orders=1)" : body;
                    transactions.executeWithoutResult(status -> send(recipient, notice));
                } catch (RuntimeException e) {
                    log.warn("哇点兑换通知投递失败 order={} recipient={}", order.orderId(), recipient, e);
                }
            }
        } catch (RuntimeException e) {
            log.warn("哇点兑换通知准备失败 order={}", order.orderId(), e);
        }
    }

    private void send(Long recipient, String content) {
        Long conversationId = conversations.findOrCreateDirect(SYSTEM_USER_ID, recipient);
        OffsetDateTime now = OffsetDateTime.now();
        Message message = new Message();
        message.setFromId(SYSTEM_USER_ID);
        message.setToId(recipient);
        message.setConversationId(conversationId);
        message.setContent(content);
        message.setReviewStatus("approved");
        message.setCreatedAt(now);
        messages.insert(message);
        conversations.touch(conversationId, now);
    }

    private static String plain(String text) {
        return text.replaceAll("[\r\n]+", " ").replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("[", "&#91;").replace("]", "&#93;");
    }
}
