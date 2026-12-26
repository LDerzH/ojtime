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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

@Component
public class ContestAwardNotifier {
    public record Pending(long id, long applicant, String applicantName, int year, String competition,
                          String prize, BigDecimal score) {}
    public record Reviewed(long id, long applicant, int year, String competition, String prize,
                           BigDecimal score, String decision, String reason) {}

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
            var reviewers = reviewers(sender, event.applicant(), true);
            String content = "**竞赛奖项认证 · 待审核**\n\n"
                    + "- 申请人：" + plain(event.applicantName()) + "（用户 #" + event.applicant() + "）\n"
                    + details(event.id(), event.year(), event.competition(), event.prize(), event.score())
                    + "\n\n请核对申请人与获奖记录是否一致，再通过或驳回。"
                    + "\n\n[打开奖项审核](/admin/contest-awards)";
            for (long reviewer : reviewers) send(sender, reviewer, event.id(), content);
        } catch (RuntimeException e) {
            log.warn("奖项审核通知准备失败 award={}", event.id(), e);
        }
    }

    @TransactionalEventListener
    public void notifyApplicant(Reviewed event) {
        try {
            String result = switch (event.decision()) {
                case "approved" -> "审核通过";
                case "rejected" -> "审核未通过";
                case "revoked" -> "认证已撤销";
                default -> throw new IllegalArgumentException("无效的奖项审核结果");
            };
            String nextStep = switch (event.decision()) {
                case "approved" -> "你可以在「我的申请」中开启主页展示，并单独选择是否显示分数。";
                case "rejected" -> "请根据审核意见核对获奖记录，确认后可在奖项页重新勾选提交。";
                default -> "该奖项已从个人主页隐藏。如需重新认证，请先核对撤销原因和获奖记录。";
            };
            String reason = event.reason() == null ? "" : "\n\n审核原因：" + plain(event.reason());
            send(systemSender(), event.applicant(), event.id(), "**竞赛奖项认证 · " + result + "**\n\n"
                    + details(event.id(), event.year(), event.competition(), event.prize(), event.score())
                    + reason + "\n\n" + nextStep + "\n\n[查看我的奖项申请](/contest-awards)");
        } catch (RuntimeException e) {
            log.warn("奖项审核结果通知准备失败 award={}", event.id(), e);
        }
    }

    private static String details(long id, int year, String competition, String prize, BigDecimal score) {
        return "- 申请编号：#" + id + "\n- 赛事：" + competition + " " + year
                + "\n- 奖次：" + plain(prize)
                + (score == null ? "" : "\n- 成绩：" + score.stripTrailingZeros().toPlainString() + " 分");
    }

    private static String plain(String text) {
        return org.springframework.web.util.HtmlUtils.htmlEscape(text)
                .replace("[", "&#91;").replace("]", "&#93;").replace("*", "&#42;")
                .replace("_", "&#95;").replace("`", "&#96;").replace("~", "&#126;");
    }

    private List<Long> reviewers(long sender, long excludedUser, boolean scopeByApplicantCampus) {
        return jdbc.queryForList("""
                    SELECT u.id FROM users u
                    WHERE coalesce(u.status, 0) = 0 AND u.id <> ? AND u.id <> ?
                      AND (u.is_owner IS TRUE OR u.username = 'LDerzH' OR EXISTS (
                          SELECT 1 FROM user_role ur JOIN role r ON r.id = ur.role_id
                          WHERE ur.user_id = u.id AND jsonb_exists(r.permissions::jsonb, ?)
                      ) AND (NOT ? OR u.campus_id = (SELECT campus_id FROM users WHERE id = ?) OR EXISTS (
                          SELECT 1 FROM user_role ur JOIN role r ON r.id = ur.role_id
                          WHERE ur.user_id = u.id AND jsonb_exists(r.permissions::jsonb, ?)
                      )))
                    """, Long.class, sender, excludedUser, PermKeys.AWARD_REVIEW,
                scopeByApplicantCampus, excludedUser, PermKeys.AWARD_REVIEW_SCHOOL);
    }

    public boolean notifySyncFailure() {
        try {
            long sender = systemSender();
            boolean delivered = false;
            for (long recipient : reviewers(sender, sender, false)) {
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
