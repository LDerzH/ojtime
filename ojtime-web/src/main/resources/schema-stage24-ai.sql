-- ============================================================
-- OJTime · 阶段24 AI 答疑助手（ai_message）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 记录用户与 AI 的问答消息，用于每日限流统计与历史回看。
--       ai_message.user_id    提问用户 users.id
--       ai_message.role       角色（user / assistant）
--       ai_message.content    正文（TEXT）
--       ai_message.problem_id 可空，关联题目内部 id（problem.id），记在 user 侧
--       ai_message.created_at 创建时间
-- 索引:
--       (user_id, created_at desc)  我的历史 + 每日限流统计
-- 幂等: CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage24-ai.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS ai_message (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users(id),
    role       VARCHAR(16) NOT NULL,
    content    TEXT        NOT NULL,
    problem_id BIGINT      NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_ai_user_created ON ai_message (user_id, created_at DESC);
