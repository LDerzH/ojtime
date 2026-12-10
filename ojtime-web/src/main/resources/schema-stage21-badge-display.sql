-- ============================================================
-- OJTime · 阶段21 徽章佩戴（名字旁展示）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: user_badge 增加 displayed 标记（用户挑最多 3 枚展示在用户名旁）。
--       并做一次幂等回填：对「没有任何佩戴徽章」的用户，默认佩戴其排序最靠前的一枚，
--       让站点立刻呈现「名字旁挂勋章」的效果。
-- 幂等: ADD COLUMN IF NOT EXISTS + 幂等 UPDATE，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage21-badge-display.sql
-- ============================================================

ALTER TABLE user_badge ADD COLUMN IF NOT EXISTS displayed BOOLEAN NOT NULL DEFAULT false;

-- 幂等回填：尚无佩戴徽章的用户，默认佩戴其已获得徽章中 sort 最小的一枚
UPDATE user_badge ub SET displayed = true
WHERE ub.id IN (
    SELECT DISTINCT ON (ub.user_id) ub.id
    FROM user_badge ub
    JOIN badge b ON b.key = ub.badge_key
    WHERE NOT EXISTS (
        SELECT 1 FROM user_badge d WHERE d.user_id = ub.user_id AND d.displayed
    )
    ORDER BY ub.user_id ASC, b.sort ASC
);
