-- ============================================================
-- OJTime · 「在线用户」统计改进 · 迁移脚本
-- 数据库: PostgreSQL 16
--
-- 需求（站长 2026-10-13）：
--   * 运行监控里的「在线用户数」原按 users.last_login_at（最近有登录记录）估算，不准；
--   * 改成按「最近活跃」统计，并让管理员看到具体在线名单。
--
-- 做法：
--   新增 users.last_active_at TIMESTAMPTZ（可空）。
--   登录用户的每次 API 请求由 JwtAuthenticationFilter → ActivityTracker 上报
--   （同一用户 60 秒内最多写库一次，节流降 DB 压力）。
--   在线 = last_active_at >= now() - 窗口（默认 5 分钟，见 ActivityTracker.ONLINE_WINDOW_MINUTES）。
--
-- 幂等：ADD COLUMN IF NOT EXISTS；允许 NULL（历史用户无活跃记录）。
--   可重复执行，第二次执行无副作用。
--
-- 执行方式（本机项目根目录 ojfinal2/ojtime-web）:
--   PGPASSWORD=<pwd> psql -h 127.0.0.1 -p 15432 -U ojtime -d ojtime -v ON_ERROR_STOP=1 \
--        -f src/main/resources/schema-user-last-active.sql
--
-- 回滚:
--   ALTER TABLE users DROP COLUMN IF EXISTS last_active_at;
-- ============================================================

-- 1) 新增列（幂等，允许 NULL）
ALTER TABLE users ADD COLUMN IF NOT EXISTS last_active_at TIMESTAMPTZ;

-- 2) 表属主 + 授权（防止读取权限导致的 500；历史踩坑：contest_excluded_user 缺此步）
ALTER TABLE users OWNER TO ojtime;
GRANT ALL ON users TO ojtime;

-- 3) 为「在线窗口」查询建索引（可选，加速 last_active_at 范围扫描）
CREATE INDEX IF NOT EXISTS idx_users_last_active_at ON users (last_active_at);
