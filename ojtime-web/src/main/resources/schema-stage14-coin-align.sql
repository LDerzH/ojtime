-- ============================================================
-- OJTime · 阶段14 金币规则对齐 HydroOJ · 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明:
--   1. domain 增加发币配置列（coin_enabled / coin_contest_enabled / coin_amount）
--   2. YHOJ(id=1) 置为 enabled=true, contest_enabled=true, amount=1（对齐原站）
--   3. shop_goods.stock 由 INTEGER 改为 BIGINT（容纳 U盘 9999999999995 等超大库存）
-- 幂等: ADD COLUMN IF NOT EXISTS + 幂等 UPDATE，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage14-coin-align.sql
-- ============================================================

-- 1. domain 表加发币配置列（对齐 HydroOJ coin 插件：coin_enabled / coin_contest_enabled / coin_amount）
ALTER TABLE domain ADD COLUMN IF NOT EXISTS coin_enabled          BOOLEAN NOT NULL DEFAULT true;
ALTER TABLE domain ADD COLUMN IF NOT EXISTS coin_contest_enabled  BOOLEAN NOT NULL DEFAULT true;
ALTER TABLE domain ADD COLUMN IF NOT EXISTS coin_amount           INTEGER NOT NULL DEFAULT 1;

-- 2. YHOJ 域按原站真实配置：每题首次 AC 发 1 币，比赛内 AC 也发
UPDATE domain
   SET coin_enabled = true,
       coin_contest_enabled = true,
       coin_amount = 1
 WHERE id = 1;

-- 3. shop_goods.stock 改为 BIGINT（幂等：仅当仍为 INTEGER 时转换）
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name   = 'shop_goods'
          AND column_name  = 'stock'
          AND data_type    = 'integer'
    ) THEN
        ALTER TABLE shop_goods ALTER COLUMN stock TYPE BIGINT USING stock::BIGINT;
    END IF;
END $$;
