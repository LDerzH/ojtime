-- ============================================================================
-- 教师个人 AI 配置支持多条 + 排序（2026-12-24）
--   teacher_ai_config_item  同一教师可保存多条 AI 配置，按 sort_order 升序优先使用
-- 仅新增表并把旧表数据搬过来；旧表 teacher_ai_config 原样保留，回退旧版时仍可读。
-- ============================================================================

CREATE TABLE IF NOT EXISTS teacher_ai_config_item (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     BIGINT       NOT NULL,
    name        VARCHAR(64),
    base_url    VARCHAR(255),
    api_key_enc TEXT,
    model       VARCHAR(128),
    enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order  INT          NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_teacher_ai_config_item_user
    ON teacher_ai_config_item (user_id, sort_order, id);

-- 旧表每人只有一条：搬进新表作为该用户的第一条（重复执行无副作用）
INSERT INTO teacher_ai_config_item (user_id, name, base_url, api_key_enc, model, enabled, sort_order, created_at, updated_at)
SELECT c.user_id, c.name, c.base_url, c.api_key_enc, c.model, COALESCE(c.enabled, TRUE), 0, c.created_at, c.updated_at
FROM teacher_ai_config c
WHERE NOT EXISTS (SELECT 1 FROM teacher_ai_config_item i WHERE i.user_id = c.user_id);
