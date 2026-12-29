package com.ojtime.web.teachai;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class TeacherAiContextService {
    public static final int MAX_CHARS = 6000;
    private static final String DEFAULT_CONTEXT_KEY = "teacherAi.defaultContext";

    private final JdbcTemplate jdbc;

    public TeacherAiContextService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String get(long userId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(c.prompt_override, btrim(s.value, chr(10)))
                FROM system_setting s
                LEFT JOIN teacher_ai_context c ON c.user_id = ?
                WHERE s.key = ?
                """, String.class, userId, DEFAULT_CONTEXT_KEY);
    }

    /** 保存教师的完整提示词。空白输入恢复站点默认。 */
    public String save(long userId, String content) {
        String text = content.strip();
        if (text.length() > MAX_CHARS) {
            text = text.substring(0, MAX_CHARS);
        }
        jdbc.update("""
                INSERT INTO teacher_ai_context (user_id, prompt_override) VALUES (?, NULLIF(?, ''))
                ON CONFLICT (user_id) DO UPDATE SET prompt_override = EXCLUDED.prompt_override, updated_at = now()
                """, userId, text);
        return text.isEmpty() ? get(userId) : text;
    }
}
