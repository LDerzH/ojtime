-- 184 · 在线 IDE 可调设置（字号 / 字体 / 编辑器主题），按用户保存，跨设备一致。
--
-- 在既有 user_ui_pref（192）上扩展三列，与 admin_card_order 同表共存：
--   ide_font_size   integer     默认 13（12~20，步进 1）
--   ide_font_family varchar(32) 默认 ''（空 = 跟随默认等宽字体；键：jetbrains/consolas/system/courier）
--   ide_theme       varchar(16) 默认 'site'（site=跟随站点 / light=强制亮 / dark=强制暗）
--
-- 幂等：可重复执行（ADD COLUMN IF NOT EXISTS）。
-- 存量行用 NOT NULL DEFAULT 补默认值，非空。

ALTER TABLE user_ui_pref ADD COLUMN IF NOT EXISTS ide_font_size   integer      NOT NULL DEFAULT 13;
ALTER TABLE user_ui_pref ADD COLUMN IF NOT EXISTS ide_font_family varchar(32)  NOT NULL DEFAULT '';
ALTER TABLE user_ui_pref ADD COLUMN IF NOT EXISTS ide_theme       varchar(16)  NOT NULL DEFAULT 'site';
