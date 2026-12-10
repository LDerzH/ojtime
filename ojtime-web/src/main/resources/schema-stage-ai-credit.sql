-- ============================================================
-- OJTime · AI 答疑「哇点兑换使用次数」· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 需求（站长确认）:
--   1) 用哇点兑换 AI 使用次数：1 哇点 = 1 次，可自选次数
--   2) 兑换得到的次数进入「额度池」，跨天有效（买了就是你的），
--      与每日免费上限叠加：先扣每日额度，超出部分扣额度池
--   3) 入口：AI 面板「剩余次数」旁 + 哇点商城页
--
-- 表: ai_credit_balance（每用户一行，剩余额度池次数）
-- ============================================================

CREATE TABLE IF NOT EXISTS ai_credit_balance (
    user_id    BIGINT PRIMARY KEY REFERENCES users(id),
    remaining  INTEGER NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 授权：应用账号 ojtime 需要读写新表（表由 postgres 用户创建）
GRANT ALL PRIVILEGES ON TABLE ai_credit_balance TO ojtime;
