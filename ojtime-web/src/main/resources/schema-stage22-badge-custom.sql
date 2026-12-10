-- ============================================================
-- OJTime · 阶段22 自定义徽章 + display 字段 · 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明:
--   1) badge 增加 display 列：挂在用户名后面展示的文本（小圆角标签）。
--      为空时前端回退显示徽章 name。
--   2) 存量徽章回填 display = name（内置 7 枚直接用名称）。
-- 幂等: ADD COLUMN IF NOT EXISTS + 幂等 UPDATE，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage22-badge-custom.sql
-- ============================================================

ALTER TABLE badge ADD COLUMN IF NOT EXISTS display VARCHAR(32);

UPDATE badge SET display = name WHERE display IS NULL;
