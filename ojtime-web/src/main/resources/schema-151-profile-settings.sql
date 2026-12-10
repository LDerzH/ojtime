-- ============================================================
-- OJTime · 151 个人资料页 · 个性签名 + 邮箱换绑验证令牌
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 背景：站长要求新增「修改个人资料」页，支持
--   1) 个性签名（≤140 字，公开展示）
--   2) 邮箱改绑（带邮件验证：验证邮件发到新邮箱，30 分钟内点链接完成）
--
-- 幂等：CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS +
--       ADD COLUMN IF NOT EXISTS，可重复执行；纯加列/加表，向后兼容。
--
-- 执行方式（VPS /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f .../schema-151-profile-settings.sql
--
-- 回滚:
--   ALTER TABLE users DROP COLUMN IF EXISTS signature;
--   DROP TABLE IF EXISTS email_change_token;
-- ============================================================

-- 1) 个性签名（≤140 字；空 = 未设置）
ALTER TABLE users ADD COLUMN IF NOT EXISTS signature VARCHAR(140);

-- 2) 邮箱换绑验证令牌（安全模型同 password_reset_token：只存 SHA-256，不存明文）
--    id         自增主键
--    user_id    归属用户 users.id（换绑成功后该用户其它未用 token 一并作废）
--    new_email  目标新邮箱（已 trim + 小写）
--    token_hash 明文 token 的 SHA-256（hex，64 字符）
--    expires_at 过期时间（签发时 = now + 30 分钟）
--    used       是否已使用
--    created_at 签发时间
--    request_ip 请求来源 IP（可选，运维溯源）
CREATE TABLE IF NOT EXISTS email_change_token (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    new_email  VARCHAR(255) NOT NULL,
    token_hash VARCHAR(64)  NOT NULL,
    expires_at TIMESTAMPTZ  NOT NULL,
    used       BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    request_ip VARCHAR(64)  NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_ect_token_hash ON email_change_token (token_hash);
CREATE INDEX IF NOT EXISTS idx_ect_user ON email_change_token (user_id);
