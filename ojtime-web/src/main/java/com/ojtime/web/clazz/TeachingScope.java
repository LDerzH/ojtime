package com.ojtime.web.clazz;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class TeachingScope {
    private final JdbcTemplate jdbc;

    public TeachingScope(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Set<Long> classes(CurrentUser teacher) {
        if (!teacher.hasPermission(PermKeys.IDENTITY_TEACHER)
                && !teacher.hasPermission(PermKeys.IDENTITY_ADMIN)) {
            return Set.of();
        }
        return Set.copyOf(jdbc.queryForList("""
                SELECT c.id FROM clazz c WHERE NOT c.deleted AND (
                    c.owner_id = ? OR EXISTS (
                        SELECT 1 FROM clazz_member cm WHERE cm.clazz_id = c.id AND cm.user_id = ?
                    )
                )
                """, Long.class, teacher.id(), teacher.id()));
    }
}
