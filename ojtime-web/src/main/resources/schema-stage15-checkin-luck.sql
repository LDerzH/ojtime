-- ============================================================
-- OJTime · 阶段15 签到运势 · 迁移脚本
-- 数据库: PostgreSQL 16
-- 说明: checkin_record 增加 luck 列（运势 0~6）
-- 幂等: ADD COLUMN IF NOT EXISTS
-- ============================================================

ALTER TABLE checkin_record ADD COLUMN IF NOT EXISTS luck INTEGER NOT NULL DEFAULT 0;