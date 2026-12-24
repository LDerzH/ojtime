-- ============================================================================
-- 教师 AI 学情助手（2026-12-24）
--   teacher_ai_conversation  教师与 AI 学情助手的会话
--   teacher_ai_message       会话内的消息（user / assistant，含工具调用轨迹）
-- 只增新表，不改动既有表；由 Flyway 随应用启动自动执行。
-- ============================================================================

CREATE TABLE IF NOT EXISTS teacher_ai_conversation (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    teacher_id  BIGINT       NOT NULL,
    title       VARCHAR(120) NOT NULL DEFAULT '新对话',
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_teacher_ai_conv_teacher
    ON teacher_ai_conversation (teacher_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS teacher_ai_message (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    conversation_id BIGINT      NOT NULL,
    teacher_id      BIGINT      NOT NULL,
    role            VARCHAR(16) NOT NULL,
    content         TEXT        NOT NULL DEFAULT '',
    reasoning       TEXT,
    tool_trace      TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_teacher_ai_msg_conv
    ON teacher_ai_message (conversation_id, id);
