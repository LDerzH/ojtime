-- ============================================================
-- OJTime · 阶段12 公告（announcement）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 对齐 HydroOJ 公告能力的精简版。
--       highlight  高亮（红字/醒目标识，前端置顶展示）
--       pin        置顶权重（整数，越大越靠前；默认 0 不置顶）
--       published  是否发布（false=草稿/隐藏，公开列表不显示）
--       views      浏览量（详情页 +1）
--       owner_id   发布人（可选，关联 users.id）
-- 幂等: CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage12-announcement.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS announcement (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title      VARCHAR(200) NOT NULL,
    content    TEXT,
    highlight  BOOLEAN     NOT NULL DEFAULT false,
    pin        INTEGER     NOT NULL DEFAULT 0,
    published  BOOLEAN     NOT NULL DEFAULT true,
    views      BIGINT      NOT NULL DEFAULT 0,
    owner_id   BIGINT      REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 公开列表按置顶权重降序 + 时间降序查询
CREATE INDEX IF NOT EXISTS idx_announcement_published
    ON announcement (pin DESC, created_at DESC) WHERE published = true;
