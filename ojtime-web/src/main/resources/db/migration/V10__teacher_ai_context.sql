-- ============================================================================
-- 教师自定义上下文（2026-12-24）
--   teacher_ai_context  每位教师一段自己写的背景/偏好，提问时随系统提示一起带给 AI
-- 只增新表；由 Flyway 随应用启动自动执行。
-- ============================================================================

CREATE TABLE IF NOT EXISTS teacher_ai_context (
    user_id    BIGINT      PRIMARY KEY,
    content    TEXT        NOT NULL DEFAULT '',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
