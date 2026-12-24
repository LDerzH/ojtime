package com.ojtime.web.teachai;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 教师自定义上下文（2026-12-24）。
 *
 * <p>教师自己写的一段背景/偏好（班级情况、讲课风格、关注点…），学情助手每次提问时
 * 追加到系统提示里；只对该教师本人生效，最长 {@link #MAX_CHARS} 字。</p>
 */
@Service
public class TeacherAiContextService {

    /** 上下文长度上限（字）。 */
    public static final int MAX_CHARS = 2000;

    private final JdbcTemplate jdbc;

    public TeacherAiContextService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 读取我的上下文；没写过返回空串。 */
    public String get(long userId) {
        List<String> rows = jdbc.query(
                "SELECT content FROM teacher_ai_context WHERE user_id = ?",
                (rs, i) -> rs.getString(1), userId);
        return rows.isEmpty() || rows.get(0) == null ? "" : rows.get(0);
    }

    /** 保存我的上下文（超过上限截断）；返回实际保存的内容。 */
    public String save(long userId, String content) {
        String text = content == null ? "" : content.trim();
        if (text.length() > MAX_CHARS) {
            text = text.substring(0, MAX_CHARS);
        }
        jdbc.update("INSERT INTO teacher_ai_context (user_id, content, updated_at) VALUES (?, ?, now()) "
                        + "ON CONFLICT (user_id) DO UPDATE SET content = EXCLUDED.content, updated_at = now()",
                userId, text);
        return text;
    }
}
