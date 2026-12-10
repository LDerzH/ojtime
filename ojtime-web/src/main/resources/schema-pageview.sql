-- ============================================================
-- OJTime · 浏览去重（按自然日：同一人同一对象每天只计 1 次）
-- 数据库: PostgreSQL 16
-- ============================================================

CREATE TABLE IF NOT EXISTS page_view (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    target_type VARCHAR(16) NOT NULL,
    target_id   BIGINT      NOT NULL,
    viewer_key  VARCHAR(64) NOT NULL,   -- 登录: u:<id>；游客: g:<ip+ua 哈希>
    view_date   DATE        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_page_view
    ON page_view(target_type, target_id, viewer_key, view_date);

GRANT ALL PRIVILEGES ON TABLE page_view TO ojtime;
GRANT USAGE, SELECT ON SEQUENCE page_view_id_seq TO ojtime;
