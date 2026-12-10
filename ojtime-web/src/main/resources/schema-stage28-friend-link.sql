-- ============================================================
-- OJTime · 阶段28 友情链接（friend_link）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 表 friend_link：
--   name        站点名称（VARCHAR(128)，必填）
--   url         站点地址（VARCHAR(512)，必填）
--   description 简介（VARCHAR(255)，可空）
--   sort        排序权重（整数，越小越靠前；默认 0）
--   enabled     是否启用（false=隐藏，公开接口不返回；默认 true）
--   created_at  创建时间
--
-- 公开接口 GET /api/links 只返回 enabled=true，按 sort asc、id asc；
-- 后台 /api/admin/links（link.manage）可见全部并增删改。
--
-- 幂等: CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage28-friend-link.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS friend_link (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name        VARCHAR(128) NOT NULL,
    url         VARCHAR(512) NOT NULL,
    description VARCHAR(255),
    sort        INTEGER      NOT NULL DEFAULT 0,
    enabled     BOOLEAN      NOT NULL DEFAULT true,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- 公开列表：仅 enabled，按 sort asc, id asc
CREATE INDEX IF NOT EXISTS idx_friend_link_enabled_sort ON friend_link (enabled, sort);
