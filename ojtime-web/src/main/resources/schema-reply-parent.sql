-- OJTime · 讨论区「回复某条回复」（楼中楼 / 引用回复）· 迁移脚本
-- 数据库: PostgreSQL 16
-- 说明: 给 discussion_reply 增加 parent_id（可空，指向 discussion_reply.id）。
--       parent_id 为空 → 回复主楼（平铺，历史行为不变）；
--       parent_id 非空 → 引用回复某条已存在的回复。
--       存量行 parent_id 为 NULL，不重审、不改动。
-- 幂等: ADD COLUMN IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- ============================================================

ALTER TABLE discussion_reply ADD COLUMN IF NOT EXISTS parent_id BIGINT;

-- 引用关系查询（父回复批量取用）
CREATE INDEX IF NOT EXISTS idx_discussion_reply_parent ON discussion_reply (parent_id);
