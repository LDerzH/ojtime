-- 145 修改用户名功能：users 表新增「改名计数」与「上次改名时间」
-- 幂等：可重复执行（IF NOT EXISTS）。
--
-- rename_count    : 用户自行改名次数；0 = 从未改过（终身首次免费），之后每次扣 user.renameCoinCost 金币。
--                   管理员代改不增加此计数。
-- last_rename_at  : 上次自行改名时间；用于 7 天冷却判定（管理员代改不写此列）。

ALTER TABLE users ADD COLUMN IF NOT EXISTS rename_count int NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN IF NOT EXISTS last_rename_at timestamptz;
