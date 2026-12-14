-- 136 「我的文件」：user_file 表 + user_file_share 分享表
-- 幂等脚本：可重复执行（IF NOT EXISTS 全覆盖）。建议以 `psql -v ON_ERROR_STOP=1 -f` 执行。
-- 新建日期：2026-09-27

-- 1) 用户私人文件表 -------------------------------------------------------------
-- 落盘路径 storage_path 相对 ojtime.storage.root（如 myfiles/ab/cd/<hash>.<ext>），永不外泄。
-- 物理文件按 hash 去重（同内容只落盘一份）；逻辑记录按 owner 各存一条（私有）。
CREATE TABLE IF NOT EXISTS user_file (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_id      BIGINT       NOT NULL REFERENCES users(id),
    file_name     VARCHAR(255) NOT NULL,
    mime          VARCHAR(128) NOT NULL,
    ext           VARCHAR(16)  NOT NULL,
    size_bytes    BIGINT       NOT NULL,
    hash          CHAR(64)     NOT NULL,
    storage_path  VARCHAR(512) NOT NULL,
    deleted       BOOLEAN      NOT NULL DEFAULT false,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

ALTER TABLE user_file ADD COLUMN IF NOT EXISTS public_reference BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_user_file_owner       ON user_file(owner_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_user_file_owner_alive ON user_file(owner_id) WHERE deleted = false;
CREATE INDEX IF NOT EXISTS idx_user_file_hash        ON user_file(hash);

-- 2) 文件分享链接表（方案 B：随机 token 链接） -----------------------------------
-- 外部只见 token（128bit 熵）；file_id / storage_path 一律不外泄。
CREATE TABLE IF NOT EXISTS user_file_share (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    file_id          BIGINT      NOT NULL REFERENCES user_file(id),
    owner_id         BIGINT      NOT NULL REFERENCES users(id),
    token            VARCHAR(64) NOT NULL,
    expire_at        TIMESTAMPTZ,
    download_count   BIGINT      NOT NULL DEFAULT 0,
    last_download_at TIMESTAMPTZ,
    revoked          BOOLEAN     NOT NULL DEFAULT false,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_user_file_share_token ON user_file_share(token);
CREATE INDEX IF NOT EXISTS idx_user_file_share_file  ON user_file_share(file_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_user_file_share_owner ON user_file_share(owner_id, created_at DESC);
