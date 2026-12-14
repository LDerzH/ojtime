package com.ojtime.web.ai;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Component
class AiContestGuard {
    static final String NOTICE = "这道题属于正在进行的比赛，AI 答疑暂停。请诚信应考，独立作答，比赛结束后可以再来讨论。";
    private static final Pattern SPACES = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);
    private final JdbcTemplate jdbc;

    AiContestGuard(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void check(CurrentUser user, Long requestedId, Long conversationProblemId, List<String> messages) {
        if (PermissionService.hasAny(user, PermKeys.IDENTITY_TEACHER, PermKeys.IDENTITY_ADMIN)) return;
        String combined = String.join("\n", messages).toLowerCase(Locale.ROOT);
        String compact = compact(combined);
        boolean blocked = Boolean.TRUE.equals(jdbc.query("""
                SELECT DISTINCT c.id, p.id AS problem_id, p.pid, p.title, left(p.content, 4000) AS excerpt,
                       coalesce(c.kind, 'contest') = 'contest' AS is_contest
                FROM contest c JOIN contest_problem cp ON cp.contest_id = c.id
                JOIN problem p ON p.id = cp.problem_id AND NOT p.deleted
                WHERE NOT c.deleted AND (coalesce(c.kind, 'contest') = 'contest' OR c.rule = 'OI')
                  AND (c.begin_at IS NULL OR c.begin_at <= now())
                  AND (c.end_at IS NULL OR c.end_at > now())
                  AND (c.journey_student_id IS NULL OR c.journey_student_id = ?)
                """, rs -> {
            while (rs.next()) {
                Long problemId = rs.getLong("problem_id");
                if (problemId.equals(requestedId) || problemId.equals(conversationProblemId)) return true;
                if (!rs.getBoolean("is_contest")) continue;
                String path = "/contests/" + rs.getLong("id");
                if (Pattern.compile(Pattern.quote(path) + "(?![0-9])").matcher(combined).find()
                        || refersToProblem(combined, compact, rs.getString("pid"), rs.getString("title"),
                                rs.getString("excerpt"))) return true;
            }
            return false;
        }, user.id()));
        if (blocked) throw new AccessDeniedException(NOTICE);
    }

    static boolean refersToProblem(String text, String compactText, String pid, String title, String excerpt) {
        if (pid != null && Pattern.compile("(?<![a-z0-9_])" + Pattern.quote(pid.toLowerCase(Locale.ROOT))
                + "(?![a-z0-9_])").matcher(text).find()) return true;
        if (title != null && !title.isBlank()) {
            String name = compact(title);
            if ((name.length() >= 4 && compactText.contains(name))
                    || compactText.contains("《" + name + "》")) return true;
        }
        if (excerpt == null) return false;
        for (String line : excerpt.split("\\R")) {
            String sample = compact(line);
            if (sample.length() >= 64 && compactText.contains(sample.substring(0, 64))) return true;
        }
        return false;
    }

    private static String compact(String text) {
        return SPACES.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("");
    }
}
