-- ============================================================
-- OJTime · 阶段36 注册邮箱必填 + 唯一 · 迁移脚本
-- 数据库: PostgreSQL 16
--
-- 背景：站长要求「注册邮箱必填 + 唯一」。
--   应用层（AuthService.register）已做：必填 + 格式 + 唯一（大小写不敏感）校验，
--   并统一 trim + 小写落库。本脚本在 DB 层再加一道兜底：lower(email) 唯一索引
--   （部分索引，仅约束非空且非空的 email —— 历史数据/批量导入允许 email 为空）。
--
-- 索引口径：UNIQUE INDEX ON users (lower(email)) WHERE email IS NOT NULL AND email <> ''
--   → 大小写不敏感（A@x.com 与 a@x.com 视为同一邮箱）
--   → 空/NULL 邮箱不受约束（不影响历史数据与「可选邮箱」的批量导入）
--
-- 【前置检查】建索引前务必确认现有数据无「大小写不敏感」重复邮箱，否则迁移失败。
--   已在本次执行前检查（2026-09-22）：
--     SELECT lower(btrim(email)), count(*) FROM users
--      WHERE email IS NOT NULL AND btrim(email) <> ''
--      GROUP BY lower(btrim(email)) HAVING count(*) > 1;
--   → 无结果（0 组冲突），可安全建索引。
--   如需复查，执行上面这条 SQL；若有结果，请先人工清洗重复邮箱再执行本脚本。
--
-- 幂等：CREATE UNIQUE INDEX IF NOT EXISTS，可重复执行。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage36-user-email-unique.sql
--
-- 回滚:
--   DROP INDEX IF EXISTS uq_users_email;
--   （仅删索引；users.email 数据不受影响）
-- ============================================================

CREATE UNIQUE INDEX IF NOT EXISTS uq_users_email
    ON users (lower(email))
    WHERE email IS NOT NULL AND email <> '';
