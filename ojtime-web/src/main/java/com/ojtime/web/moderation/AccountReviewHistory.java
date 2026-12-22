package com.ojtime.web.moderation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

@Service
public class AccountReviewHistory {
    private final JdbcTemplate jdbc;

    public AccountReviewHistory(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(Long userId, String kind, String action, String reason, OffsetDateTime occurredAt) {
        record(userId, kind, null, action, reason, occurredAt);
    }

    public void record(Long userId, String kind, Long subjectId, String action, String reason, OffsetDateTime occurredAt) {
        if (userId == null) return;
        jdbc.update("""
            INSERT INTO account_review_event(user_id, kind, subject_id, action, reason, occurred_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """, userId, kind, subjectId, action, reason, occurredAt);
    }

    public List<Entry> list(String kind, long userId, long subjectId, long before) {
        return jdbc.query("""
            SELECT e.id, e.user_id, u.username, e.subject_id, e.action, e.reason, e.occurred_at
            FROM account_review_event e LEFT JOIN users u ON u.id = e.user_id
            WHERE e.kind = ? AND (? = 0 OR e.user_id = ?) AND (? = 0 OR e.id < ?)
              AND (? = 0 OR e.subject_id = ?)
            ORDER BY e.id DESC LIMIT 21
            """, (rs, row) -> new Entry(rs.getLong("id"), rs.getLong("user_id"),
                rs.getString("username"), rs.getObject("subject_id", Long.class), rs.getString("action"), rs.getString("reason"),
                rs.getObject("occurred_at", OffsetDateTime.class)), kind, userId, userId, before, before, subjectId, subjectId);
    }

    public record Entry(long id, long userId, String username, Long subjectId, String action, String reason, OffsetDateTime occurredAt) {}
}
