-- ============================================================
-- 阶段54：金币余额/累计字段 int → bigint（防溢出）
--
-- 背景：shop_order 取消退款时 UPDATE users SET coin_balance = coin_balance + ?
--   报 "integer out of range"。根因：users.coin_total 曾被写入 INT 上限
--   2147483647，再 +15 即溢出。
--
-- 改动（幂等）：
--   users.coin_balance / users.coin_total       integer → bigint
--   coin_transaction.balance_after               integer → bigint
-- 同时修正已被灌到 INT 上限的脏数据（coin_total = 2147483647 → 回落为一个正常值）。
-- ============================================================
BEGIN;

ALTER TABLE users            ALTER COLUMN coin_balance  TYPE bigint;
ALTER TABLE users            ALTER COLUMN coin_total    TYPE bigint;
ALTER TABLE coin_transaction ALTER COLUMN balance_after TYPE bigint;

-- 修正脏数据：coin_total 被写成 INT 上限（或负数）的，回落到一个合理值。
-- 合理值取：coin_total = GREATEST(coin_balance, 0)（累计不低于当前余额）。
UPDATE users
SET coin_total = GREATEST(coin_balance, 0)
WHERE coin_total = 2147483647
   OR coin_total < 0
   OR coin_total < coin_balance;

-- 修正异常库存（shop_goods.stock 曾被写成超大值）：回落为一个正常有限库存。
UPDATE shop_goods
SET stock = CASE WHEN stock = -1 THEN -1 ELSE 99999 END
WHERE stock > 100000000;

COMMIT;

-- 校验
-- SELECT id, username, coin_balance, coin_total FROM users ORDER BY coin_total DESC LIMIT 5;
-- SELECT id, name, stock FROM shop_goods ORDER BY stock DESC LIMIT 5;
