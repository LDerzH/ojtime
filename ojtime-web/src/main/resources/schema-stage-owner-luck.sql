-- ============================================================
-- OJTime · 站长设置「签到运势绑定」· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 需求（站长确认）:
--   1) 站长设置面板可对【指定用户 ID】绑定固定运势（永久 / 仅指定日期两种模式）
--   2) 支持自定义运势（名称/颜色/描述随绑定走，独立于内置 7 档）
--   3) 自定义运势【不进入随机池】，仅在绑定时生效
--   4) 内置 7 档（0~6）仍为正常签到的随机池；自定义档位值从 100 起
--
-- 表: checkin_user_luck
-- ============================================================

CREATE TABLE IF NOT EXISTS checkin_user_luck (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES users(id),
    tier_value   INTEGER      NOT NULL,
    tier_name    VARCHAR(32)  NOT NULL,
    tier_color   VARCHAR(16),
    tier_desc    VARCHAR(200),
    mode         VARCHAR(16)  NOT NULL DEFAULT 'PERMANENT',  -- PERMANENT | ONCE
    target_date  DATE,                                        -- mode=ONCE 时生效日期
    enabled      BOOLEAN      NOT NULL DEFAULT TRUE,
    remark       VARCHAR(200),
    created_by   BIGINT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_checkin_user_luck_user ON checkin_user_luck(user_id);

-- 同一用户「永久」绑定唯一；「一次性」按 (user_id, target_date) 唯一
CREATE UNIQUE INDEX IF NOT EXISTS uq_checkin_user_luck_perm
    ON checkin_user_luck(user_id) WHERE mode = 'PERMANENT';
CREATE UNIQUE INDEX IF NOT EXISTS uq_checkin_user_luck_once
    ON checkin_user_luck(user_id, target_date) WHERE mode = 'ONCE';

-- 授权：应用账号 ojtime 需要读写新表（表由 postgres 用户创建）
GRANT ALL PRIVILEGES ON TABLE checkin_user_luck TO ojtime;
GRANT USAGE, SELECT ON SEQUENCE checkin_user_luck_id_seq TO ojtime;
