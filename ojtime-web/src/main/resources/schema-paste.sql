-- 157 「云剪贴板」：paste 表（仿洛谷 Luogu Paste）
-- 幂等脚本：可重复执行（IF NOT EXISTS 全覆盖）。建议以 `psql -v ON_ERROR_STOP=1 -f` 执行。
-- 新建日期：2026-10-09

-- 每条剪贴板：标题（可空）+ 内容（Markdown）；visibility 私有/公开；
-- short_id 为 URL 短码（8~10 位随机串，全局唯一），拿到链接即可访问公开条目。
CREATE TABLE IF NOT EXISTS paste (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    short_id    VARCHAR(16)  NOT NULL,
    user_id     BIGINT       NOT NULL REFERENCES users(id),
    title       VARCHAR(200),
    content     TEXT         NOT NULL,
    visibility  VARCHAR(16)  NOT NULL DEFAULT 'private',
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_paste_visibility CHECK (visibility IN ('private', 'public'))
);

-- URL 短码唯一（查单个剪贴板 / 生成时防撞）
CREATE UNIQUE INDEX IF NOT EXISTS uq_paste_short_id ON paste(short_id);

-- 我的剪贴板列表（按创建时间倒序分页）
CREATE INDEX IF NOT EXISTS idx_paste_user_created ON paste(user_id, created_at DESC);
