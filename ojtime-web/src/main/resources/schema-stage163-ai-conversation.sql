-- ============================================================
-- OJTime · 阶段163 AI 答疑「会话（对话历史）」· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明:
--   1) 新增 ai_conversation（会话表）：一个用户可有多个会话，支持软删。
--   2) ai_message 增加 conversation_id，把扁平的历史消息归属到会话。
--   3) 历史数据迁移：每个有历史消息但无会话归属的用户，建一个「历史对话」会话，
--      并把其 conversation_id IS NULL 的消息全部归入（老历史不丢、列表可见）。
-- 幂等: CREATE TABLE/INDEX IF NOT EXISTS + ALTER TABLE ADD COLUMN IF NOT EXISTS +
--       「仅处理 conversation_id IS NULL」的迁移，可重复执行。
-- 执行方式（在 VPS 项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage163-ai-conversation.sql
-- ============================================================

-- 1) 会话表
CREATE TABLE IF NOT EXISTS ai_conversation (
    id         bigserial PRIMARY KEY,
    user_id    bigint       NOT NULL,
    title      varchar(120) NOT NULL DEFAULT '新对话',
    problem_id bigint,
    deleted    boolean      NOT NULL DEFAULT false,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_ai_conv_user ON ai_conversation (user_id, updated_at DESC);

-- 2) 消息归属会话
ALTER TABLE ai_message ADD COLUMN IF NOT EXISTS conversation_id bigint;
CREATE INDEX IF NOT EXISTS idx_ai_msg_conv ON ai_message (conversation_id, id);

-- 3) 历史数据迁移（幂等）
--    为每个「还有无会话归属消息」的用户建一个「历史对话」会话，并把这些消息归入。
WITH new_convs AS (
    INSERT INTO ai_conversation (user_id, title, created_at, updated_at)
    SELECT m.user_id,
           '历史对话',
           min(m.created_at),
           coalesce(max(m.created_at), now())
    FROM ai_message m
    WHERE m.conversation_id IS NULL
    GROUP BY m.user_id
    RETURNING id, user_id
)
UPDATE ai_message m
SET conversation_id = nc.id
FROM new_convs nc
WHERE m.conversation_id IS NULL
  AND m.user_id = nc.user_id;

-- 4) 管理员默认权限集：新增权限点 ai.manage（阶段163，管理员专属）
--    给内置「管理员」角色补上该权限点（幂等：已存在则不动）。
--    站点所有者（LDerzH / admin）权限恒为全量，无需此处处理。
UPDATE role
SET permissions = (permissions::jsonb || '["ai.manage"]'::jsonb)::text,
    updated_at  = now()
WHERE name = '管理员'
  AND NOT (permissions::jsonb ? 'ai.manage');
