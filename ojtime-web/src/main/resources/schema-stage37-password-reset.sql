-- ============================================================
-- OJTime · 阶段37 邮件能力 · 忘记密码重置令牌（password_reset_token）
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 背景：站长要求「忘记密码 → 邮件重置链接」（链接有效期 30 分钟）。
--   出于安全，库中【不存明文 token】，只存其 SHA-256 十六进制摘要：
--   即便数据库泄露，攻击者也无法直接拿来重置密码（token 明文只在邮件里）。
--
-- 列说明：
--   id         自增主键
--   user_id    归属用户 users.id（重置后该用户其它未用 token 一并作废）
--   token_hash 明文 token 的 SHA-256（hex，64 字符），唯一
--   expires_at 过期时间（签发时 = now + 30 分钟）
--   used       是否已使用（true 后不可再用）
--   created_at 签发时间
--   request_ip 请求来源 IP（可选，运维溯源用；经 Nginx 转发取 X-Forwarded-For 首跳）
--
-- 索引:
--   uq_prt_token_hash  (token_hash) 校验链接时按哈希点查
--   idx_prt_user       (user_id)    用户维度清理/作废
--
-- 幂等: CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS + ADD COLUMN IF NOT EXISTS，可重复执行。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage37-password-reset.sql
--
-- 回滚:
--   DROP TABLE IF EXISTS password_reset_token;
--   （仅删本表；users 数据不受影响）
-- ============================================================

CREATE TABLE IF NOT EXISTS password_reset_token (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used       BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    request_ip VARCHAR(64) NULL
);

-- 幂等补列（若表由更早的草案建出且缺列）
ALTER TABLE password_reset_token ADD COLUMN IF NOT EXISTS request_ip VARCHAR(64) NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_prt_token_hash ON password_reset_token (token_hash);
CREATE INDEX IF NOT EXISTS idx_prt_user ON password_reset_token (user_id);
