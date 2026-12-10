-- 140 · 内容版本历史（公告 / 讨论帖 / 讨论回复 / 题解）
-- 幂等：可重复执行。
-- 每条记录 = 某次操作（edit/delete/rollback）发生「之前」的内容快照。

CREATE TABLE IF NOT EXISTS content_version (
    id           BIGSERIAL PRIMARY KEY,
    content_type VARCHAR(32)  NOT NULL,   -- announcement | discussion | discussion_reply | solution
    content_id   BIGINT       NOT NULL,
    version_no   INTEGER      NOT NULL,
    title        VARCHAR(255),
    content      TEXT,
    action       VARCHAR(16)  NOT NULL,   -- edit | delete | rollback
    operator_id  BIGINT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_content_version_no
    ON content_version (content_type, content_id, version_no);

CREATE INDEX IF NOT EXISTS idx_content_version_lookup
    ON content_version (content_type, content_id, version_no DESC);
