-- 更新日志（changelog）表 —— 幂等迁移
-- 记录每次版本改动：版本号、日期、改动要点、备注，供管理后台维护展示。
-- items 用 text 存 markdown 列表（多条要点用换行分隔，前端用 markdown 渲染），
-- 实现最简单且前端渲染灵活。

CREATE TABLE IF NOT EXISTS changelog (
    id          BIGSERIAL PRIMARY KEY,
    version     VARCHAR(32)  NOT NULL,          -- 版本号，如 1.0.1
    released_at DATE NOT NULL DEFAULT CURRENT_DATE, -- 发布日期
    items       TEXT NOT NULL DEFAULT '',       -- 改动要点（markdown 列表，多条用换行）
    note        VARCHAR(255),                   -- 可选备注/标题
    created_by  BIGINT,                         -- 创建人 user id
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 索引：按版本号/发布日期倒序
CREATE INDEX IF NOT EXISTS idx_changelog_released_at ON changelog (released_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_changelog_version ON changelog (version DESC);
