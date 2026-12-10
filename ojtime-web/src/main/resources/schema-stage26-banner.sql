-- ============================================================
-- OJTime · 阶段26 运营功能（横幅 banner + 内容审核 report）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 一、横幅 banner
--       title     标题（VARCHAR(128)，后台标识用，首页可作 alt/Caption）
--       image_url 图片地址（VARCHAR(512)，必填）
--       link_url  点击跳转地址（VARCHAR(512)，可空）
--       sort      排序权重（整数，越小越靠前；默认 0）
--       enabled   是否启用（false=隐藏，公开接口不返回）
--       created_at 创建时间
--
-- 二、内容审核 report（举报）
--       target_type 'discussion' | 'reply'
--       target_id   被举报的 discussion.id / discussion_reply.id
--       reporter_id 举报人 users.id
--       reason      举报原因（VARCHAR(255)）
--       status      pending（待处理）| resolved（已处理-已删内容）| ignored（已忽略）
--       created_at  举报时间
--
-- 幂等: CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage26-banner.sql
-- ============================================================

-- ------------------------------------------------------------------
-- 一、横幅
-- ------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS banner (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title      VARCHAR(128) NOT NULL,
    image_url  VARCHAR(512) NOT NULL,
    link_url   VARCHAR(512),
    sort       INTEGER      NOT NULL DEFAULT 0,
    enabled    BOOLEAN      NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- 公开列表：仅 enabled，按 sort asc, id asc
CREATE INDEX IF NOT EXISTS idx_banner_enabled_sort ON banner (enabled, sort);

-- ------------------------------------------------------------------
-- 二、内容审核 report
-- ------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS report (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    target_type VARCHAR(16)  NOT NULL,
    target_id   BIGINT       NOT NULL,
    reporter_id BIGINT       NOT NULL REFERENCES users(id),
    reason      VARCHAR(255) NOT NULL,
    status      VARCHAR(16)  NOT NULL DEFAULT 'pending',
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- 管理列表：按状态筛选 + 时间倒序
CREATE INDEX IF NOT EXISTS idx_report_status_created ON report (status, created_at DESC);
-- 防重复举报同一目标同一人（幂等判重）
CREATE INDEX IF NOT EXISTS idx_report_reporter_target ON report (reporter_id, target_type, target_id);
