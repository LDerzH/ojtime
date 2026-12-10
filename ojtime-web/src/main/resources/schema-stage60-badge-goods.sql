-- ============================================================
-- OJTime · 阶段60 徽章类商品「兑换即自动发放」+「专属定制徽章（需审核）」· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 需求（站长确认）:
--   1) 商品支持三种「发放类型」：
--        none        普通商品（兑换后订单 PENDING，等人工发放，行为同现状）
--        badge_auto  指定徽章：兑换扣币后【立即自动授予】对应徽章，订单直接 DONE
--        badge_custom 专属定制徽章：兑换扣币后订单 PENDING + 待审核，
--                    学生提交自定义内容 → 管理员【通过】或【驳回（退币）】
--   2) 定制徽章审核通过后，为该学生生成一枚【专属徽章】（动态 badge 记录 + 授予）。
--      徽章支持自定义样式：背景色 / 文字颜色 / 字号 / 加粗（普通内置徽章这些列为空，
--      前端按默认样式渲染 → 完全向后兼容）。
--
-- 改动清单（全部「加列」，不改既有列类型；加列均可空或带默认，幂等）:
--   shop_goods: grant_type, badge_key
--   shop_order: grant_type(下单快照), grant_status, custom_style, reject_reason,
--               reviewed_by, reviewed_at
--   badge:      bg_color, text_color, font_size, bold
--   数据:
--     * 新建 3 枚徽章定义：初入门径 / 神功大成 / 绝世魔头
--     * 商品 id 4/5/6 配成 badge_auto + 对应 badge_key
--     * 商品 id 8     配成 badge_custom
--
-- 幂等: ADD COLUMN IF NOT EXISTS / INSERT ... ON CONFLICT DO NOTHING / UPDATE 条件命中，
--       可重复执行（第二次执行无副作用）。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage60-badge-goods.sql
--
-- 回滚:
--   ALTER TABLE shop_goods DROP COLUMN IF EXISTS grant_type, DROP COLUMN IF EXISTS badge_key;
--   ALTER TABLE shop_order DROP COLUMN IF EXISTS grant_type, DROP COLUMN IF EXISTS grant_status,
--                          DROP COLUMN IF EXISTS custom_style, DROP COLUMN IF EXISTS reject_reason,
--                          DROP COLUMN IF EXISTS reviewed_by, DROP COLUMN IF EXISTS reviewed_at;
--   ALTER TABLE badge DROP COLUMN IF EXISTS bg_color, DROP COLUMN IF EXISTS text_color,
--                     DROP COLUMN IF EXISTS font_size, DROP COLUMN IF EXISTS bold;
--   DELETE FROM badge WHERE key IN ('init_badge','master_badge','devil_badge');
--   UPDATE shop_goods SET grant_type='none', badge_key=NULL WHERE id IN (4,5,6,8);
-- ============================================================

BEGIN;

-- ------------------------------------------------------------------
-- 1. shop_goods：发放类型 + 关联徽章
-- ------------------------------------------------------------------
-- grant_type: none（普通，人工发放）| badge_auto（指定徽章，兑换即发）| badge_custom（专属定制，需审核）
ALTER TABLE shop_goods ADD COLUMN IF NOT EXISTS grant_type varchar(20) NOT NULL DEFAULT 'none';
-- badge_key: grant_type=badge_auto 时指向 badge.key（如 init_badge）
ALTER TABLE shop_goods ADD COLUMN IF NOT EXISTS badge_key  varchar(50);

-- ------------------------------------------------------------------
-- 2. shop_order：审核状态 + 定制内容 + 驳回理由 + 审核人
-- ------------------------------------------------------------------
-- grant_type: 下单时对商品发放类型的快照（避免商品被改/删后订单语义丢失）
ALTER TABLE shop_order ADD COLUMN IF NOT EXISTS grant_type   varchar(20);
-- grant_status: 仅 badge_custom 有意义：PENDING_REVIEW / APPROVED / REJECTED（普通商品为空）
ALTER TABLE shop_order ADD COLUMN IF NOT EXISTS grant_status varchar(20);
-- custom_style: 学生提交的定制内容，JSON 文本
--   { name, icon, fontSize, bold, bgColor, textColor, description }
--   用 text 存 JSON（与项目既有做法一致，如 role.permissions 也是 text 存 JSON，
--   避免 JDBC 对 jsonb 的隐式转换问题）。
ALTER TABLE shop_order ADD COLUMN IF NOT EXISTS custom_style  text;
ALTER TABLE shop_order ADD COLUMN IF NOT EXISTS reject_reason varchar(255);
ALTER TABLE shop_order ADD COLUMN IF NOT EXISTS reviewed_by   bigint;
ALTER TABLE shop_order ADD COLUMN IF NOT EXISTS reviewed_at   timestamptz;

-- 管理端按「待审核」筛选时走该索引（可空列，NULL 不占索引项）
CREATE INDEX IF NOT EXISTS idx_shop_order_grant_status ON shop_order (grant_status);

-- ------------------------------------------------------------------
-- 3. badge：自定义样式（普通内置徽章留空 → 前端按默认样式渲染）
-- ------------------------------------------------------------------
ALTER TABLE badge ADD COLUMN IF NOT EXISTS bg_color  varchar(20);  -- 背景色，如 #409EFF
ALTER TABLE badge ADD COLUMN IF NOT EXISTS text_color varchar(20); -- 文字/图标色
ALTER TABLE badge ADD COLUMN IF NOT EXISTS font_size integer;      -- 字号（px）
ALTER TABLE badge ADD COLUMN IF NOT EXISTS bold      boolean;      -- 是否加粗

-- ------------------------------------------------------------------
-- 4. 徽章定义（幂等）：三枚「指定徽章」商品对应徽章
-- ------------------------------------------------------------------
INSERT INTO badge (key, name, description, icon, sort) VALUES
    ('init_badge',   '初入门径', '商城兑换徽章：初入门径', 'Compass',   110),
    ('master_badge', '神功大成', '商城兑换徽章：神功大成', 'GoldMedal', 120),
    ('devil_badge',  '绝世魔头', '商城兑换徽章：绝世魔头', 'Lightning', 130)
ON CONFLICT (key) DO NOTHING;

-- display 回填（幂等）：为空则用名称（与 stage22 一致）
UPDATE badge SET display = name WHERE display IS NULL;

-- ------------------------------------------------------------------
-- 5. 商品发放类型配置（幂等 UPDATE）
-- ------------------------------------------------------------------
-- id 4/5/6：指定徽章 → 兑换即自动发放
UPDATE shop_goods SET grant_type = 'badge_auto',   badge_key = 'init_badge'   WHERE id = 4;
UPDATE shop_goods SET grant_type = 'badge_auto',   badge_key = 'master_badge' WHERE id = 5;
UPDATE shop_goods SET grant_type = 'badge_auto',   badge_key = 'devil_badge'  WHERE id = 6;
-- id 8：专属定制徽章 → 需审核
UPDATE shop_goods SET grant_type = 'badge_custom', badge_key = NULL          WHERE id = 8;

COMMIT;

-- ------------------------------------------------------------------
-- 校验（可选，人工核对）
-- ------------------------------------------------------------------
-- SELECT id, name, grant_type, badge_key FROM shop_goods ORDER BY id;
-- SELECT key, name, icon, bg_color, text_color, font_size, bold FROM badge ORDER BY sort;
