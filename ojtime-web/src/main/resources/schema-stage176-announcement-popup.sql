-- ============================================================
-- OJTime · 阶段176 公告进站弹窗强提醒 · 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明:
--   announcement.popup            是否进站弹窗提醒（默认 false）
--   announcement.popup_deadline   弹窗截止时间（popup=true 时必填；过期不再弹）
--   新表 announcement_popup_read  用户已读记录（user_id + announcement_id 唯一）
-- 幂等: ADD COLUMN IF NOT EXISTS + CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS
-- 执行:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage176-announcement-popup.sql
-- ============================================================

ALTER TABLE announcement
    ADD COLUMN IF NOT EXISTS popup BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE announcement
    ADD COLUMN IF NOT EXISTS popup_deadline TIMESTAMPTZ;

-- 待弹公告：popup=true 且未过期 且 已发布（按创建时间倒序取最新一条）
CREATE INDEX IF NOT EXISTS idx_announcement_popup
    ON announcement (created_at DESC) WHERE popup = true AND published = true;

-- 用户已读记录（每用户每条公告仅一次）
CREATE TABLE IF NOT EXISTS announcement_popup_read (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES users(id),
    announcement_id BIGINT NOT NULL REFERENCES announcement(id) ON DELETE CASCADE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_ann_popup_read UNIQUE (user_id, announcement_id)
);

CREATE INDEX IF NOT EXISTS idx_ann_popup_read_user
    ON announcement_popup_read (user_id);
