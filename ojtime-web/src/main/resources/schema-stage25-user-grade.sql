-- ============================================================
-- OJTime · 阶段25 用户年级字段（users.grade）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 「学生名册」按 年级 / 班级 组织学生；users 增加 grade 列。
--       grade  年级（如「高一」「2026级」「初二」），可空；VARCHAR(16)。
--       复用已有 users.realname 作为实名。
-- 幂等: ALTER TABLE ... ADD COLUMN IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage25-user-grade.sql
-- ============================================================

ALTER TABLE users ADD COLUMN IF NOT EXISTS grade VARCHAR(16);
