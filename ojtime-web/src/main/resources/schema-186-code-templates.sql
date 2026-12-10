-- 186 · 各语言代码模板（IDE 新建代码时自动填入），按用户保存，跨设备一致。
--
-- 在既有 user_ui_pref（192/184）上再扩展一列，与 admin_card_order / ide_* 同表共存：
--   code_templates text  —— JSON 对象：{ "cpp": "...", "python": "...", "java": "...", "pascal": "..." }
--
-- 幂等：可重复执行（ADD COLUMN IF NOT EXISTS）。
-- 列可空（历史行 NULL 视为「未设置」，前端用内置默认模板兜底）。

ALTER TABLE user_ui_pref ADD COLUMN IF NOT EXISTS code_templates text;
