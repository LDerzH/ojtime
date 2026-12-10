-- 190 · 在线 IDE 布局三档切换（常规 / 宽屏 / 全屏），按用户保存，跨设备一致。
--
-- 在既有 user_ui_pref（192/184/186）上再扩展一列，与 admin_card_order / ide_* 同表共存：
--   ide_layout varchar(16) NOT NULL DEFAULT 'normal'
--     normal     = 常规（页面原宽 max-width:1240，左题面 + 右 IDE 各半）
--     wide       = 宽屏（页面放宽，左题面 + 右 IDE 各半）
--     fullscreen = 全屏（编辑器铺满整个视口，题面隐藏）
--
-- 幂等：可重复执行（ADD COLUMN IF NOT EXISTS）。
-- 存量行用 NOT NULL DEFAULT 补默认值 'normal'（= 现状，不改变现有行为）。

ALTER TABLE user_ui_pref ADD COLUMN IF NOT EXISTS ide_layout varchar(16) NOT NULL DEFAULT 'normal';
