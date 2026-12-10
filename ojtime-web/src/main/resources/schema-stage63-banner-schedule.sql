-- ============================================================
-- OJTime · 阶段63 横幅定时上下线 · 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 需求：横幅支持「上线时间 / 下线时间」，到点自动上下线。
--   在 banner 表新增两个可空时间列：
--     start_at timestamptz  上线时间（为空=不限开始，立即可见）
--     end_at   timestamptz  下线时间（为空=不限结束，永久可见）
--
-- 可见性口径（公开接口 GET /api/banners，服务端计算，不写库）：
--   enabled = false                                  → 永不显示
--   start_at 为空                                    → 不限开始
--   end_at   为空                                    → 不限结束
--   now < start_at  或  now > end_at                 → 不显示
--   其余（start_at <= now <= end_at，闭区间）        → 显示
--
-- 幂等: ALTER TABLE ... ADD COLUMN IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage63-banner-schedule.sql
-- ============================================================

-- 一、新增上线 / 下线时间列（可空）
ALTER TABLE banner ADD COLUMN IF NOT EXISTS start_at TIMESTAMPTZ;
ALTER TABLE banner ADD COLUMN IF NOT EXISTS end_at   TIMESTAMPTZ;

-- 二、可见性查询辅助索引：公开接口按 enabled + 时间窗过滤
CREATE INDEX IF NOT EXISTS idx_banner_window ON banner (enabled, start_at, end_at);

-- 三、注释（便于运维识别）
COMMENT ON COLUMN banner.start_at IS '上线时间（为空=不限开始）';
COMMENT ON COLUMN banner.end_at   IS '下线时间（为空=不限结束）';
