-- ============================================================
-- OJTime · 阶段177 比赛详情内容 · 迁移脚本
-- 数据库: PostgreSQL 16
-- 说明: contest 表新增 content（比赛说明/详情，Markdown 正文）
-- 幂等: ADD COLUMN IF NOT EXISTS
-- 执行:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage177-contest-content.sql
-- ============================================================

ALTER TABLE contest
    ADD COLUMN IF NOT EXISTS content TEXT;
