-- ============================================================
-- OJTime · 阶段13 金币 + 每日签到 + 商城兑换 · 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 对齐 HydroOJ coin/checkin 插件的精简版激励闭环。
--       users.coin_balance  当前余额
--       users.coin_total    累计获得（只增不减，扣减不计入）
--       coin_transaction    金币流水（amount 正入账/负扣减）
--       coin_first_ac       首次 AC 去重表（user_id + problem_id 唯一）
--       checkin_record      签到记录（user_id + checkin_date 唯一）
--       shop_goods          商城商品（stock = -1 表示无限）
--       shop_order          兑换订单
-- 幂等: ADD COLUMN IF NOT EXISTS + CREATE TABLE/INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage13-coin.sql
-- ============================================================

-- 1. users 表加列（金币余额 / 累计获得）
ALTER TABLE users ADD COLUMN IF NOT EXISTS coin_balance INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN IF NOT EXISTS coin_total   INTEGER NOT NULL DEFAULT 0;

-- 2. 金币流水
CREATE TABLE IF NOT EXISTS coin_transaction (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id       BIGINT       NOT NULL REFERENCES users(id),
    amount        INTEGER      NOT NULL,          -- 正=入账 负=扣减
    balance_after INTEGER      NOT NULL,          -- 变动后余额
    reason        VARCHAR(100),
    related_type  VARCHAR(30),                    -- PROBLEM / CHECKIN / GOODS / ADJUST
    related_id    BIGINT,
    operator_id   BIGINT,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_coin_transaction_user
    ON coin_transaction (user_id, id DESC);

-- 3. 首次 AC 去重表
CREATE TABLE IF NOT EXISTS coin_first_ac (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     BIGINT      NOT NULL REFERENCES users(id),
    problem_id  BIGINT      NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_coin_first_ac
    ON coin_first_ac (user_id, problem_id);

-- 4. 签到记录
CREATE TABLE IF NOT EXISTS checkin_record (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES users(id),
    checkin_date    DATE   NOT NULL,
    continuous_days INTEGER NOT NULL DEFAULT 1,
    reward_amount   INTEGER NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_checkin_record
    ON checkin_record (user_id, checkin_date);

-- 5. 商城商品
CREATE TABLE IF NOT EXISTS shop_goods (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name         VARCHAR(100) NOT NULL,
    description  TEXT,
    price        INTEGER      NOT NULL DEFAULT 0,
    stock        INTEGER      NOT NULL DEFAULT -1,  -- -1 表示无限
    pic_url      VARCHAR(500),
    is_published BOOLEAN      NOT NULL DEFAULT true,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- 6. 兑换订单
CREATE TABLE IF NOT EXISTS shop_order (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     BIGINT      NOT NULL REFERENCES users(id),
    goods_id    BIGINT      NOT NULL,
    goods_name  VARCHAR(100),
    price_cost  INTEGER     NOT NULL DEFAULT 0,     -- 本次实付（单价*数量）
    quantity    INTEGER     NOT NULL DEFAULT 1,
    status      VARCHAR(20) NOT NULL DEFAULT 'DONE',
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_shop_order_user
    ON shop_order (user_id, id DESC);
