-- ============================================================
-- OJTime · 阶段11 系统设置（system setting）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 键值对系统设置表，对齐 HydroOJ 的 setting 思路。
--       key 为点分字符串（如 site.name），value 为文本值。
--       value 无默认值时由后端代码提供兜底默认值。
-- 幂等: CREATE TABLE IF NOT EXISTS，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage11-setting.sql
-- ============================================================

-- 系统设置键值对
--   key   设置键（点分字符串），白名单见 SystemSettingService
--   value 设置值（TEXT，单值长度由后端限制 ≤ 2000 字符）
CREATE TABLE IF NOT EXISTS system_setting (
    key        VARCHAR(64) PRIMARY KEY,
    value      TEXT        NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
