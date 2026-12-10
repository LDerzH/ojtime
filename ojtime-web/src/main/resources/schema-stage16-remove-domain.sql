-- ============================================================
-- OJTime · 阶段16 彻底去域（删除 domain 概念）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明:
--   1. 金币配置（coin_enabled / coin_contest_enabled / coin_amount）
--      从 domain 表迁到 system_setting（键：coin.enabled / coin.contest_enabled / coin.amount）
--   2. 删除 problem / contest / clazz / training 四张表的 domain_id
--      外键 + 唯一约束 + 索引 + 列
--   3. problem 唯一约束 UNIQUE(domain_id, pid) → UNIQUE(pid)
--      （已核实 pid 全局无重复，安全）
--   4. 删除 domain 表
-- 幂等: 全部 IF EXISTS / IF NOT EXISTS + DO 块，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage16-remove-domain.sql
-- ============================================================

-- 1. 金币配置从 domain 迁到 system_setting（幂等：仅当 domain 表仍存在时迁入一次，
--    避免重复执行时用兜底默认值覆盖已调整过的配置）
DO $$
DECLARE
    ce  BOOLEAN;
    cce BOOLEAN;
    ca  INTEGER;
BEGIN
    IF to_regclass('public.domain') IS NOT NULL THEN
        SELECT COALESCE(coin_enabled, true),
               COALESCE(coin_contest_enabled, true),
               COALESCE(coin_amount, 1)
          INTO ce, cce, ca
          FROM domain
         ORDER BY id
         LIMIT 1;

        INSERT INTO system_setting(key, value) VALUES
          ('coin.enabled',         CASE WHEN ce  THEN 'true' ELSE 'false' END),
          ('coin.contest_enabled', CASE WHEN cce THEN 'true' ELSE 'false' END),
          ('coin.amount',          COALESCE(ca, 1)::text)
        ON CONFLICT (key) DO UPDATE
            SET value = EXCLUDED.value, updated_at = now();
    END IF;
END $$;

-- 2. 删除四张表的 domain_id 外键 + 唯一约束 + 索引 + 列（CASCADE 自动清理依赖的空缺索引/约束）
ALTER TABLE problem  DROP COLUMN IF EXISTS domain_id CASCADE;
ALTER TABLE contest  DROP COLUMN IF EXISTS domain_id CASCADE;
ALTER TABLE clazz    DROP COLUMN IF EXISTS domain_id CASCADE;
ALTER TABLE training DROP COLUMN IF EXISTS domain_id CASCADE;

-- 3. problem 唯一约束 UNIQUE(domain_id, pid) → UNIQUE(pid)
--    （用唯一索引等价实现，保证 pid 全局唯一，幂等）
CREATE UNIQUE INDEX IF NOT EXISTS problem_pid_key ON problem(pid);

-- 4. 删除 domain 表（金币配置已迁走，四表已不再引用）
DROP TABLE IF EXISTS domain CASCADE;