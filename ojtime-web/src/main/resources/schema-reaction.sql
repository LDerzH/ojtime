-- ============================================================
-- OJTime · 点赞（题解 / 讨论）· 迁移脚本
-- 数据库: PostgreSQL 16
--
-- 通用点赞表：一个用户对一个对象只能赞一次。target_type ∈ {solution, discussion}
-- ============================================================

CREATE TABLE IF NOT EXISTS reaction (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    target_type VARCHAR(16) NOT NULL,
    target_id   BIGINT      NOT NULL,
    user_id     BIGINT      NOT NULL REFERENCES users(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_reaction_user_target
    ON reaction(target_type, target_id, user_id);
CREATE INDEX IF NOT EXISTS idx_reaction_target
    ON reaction(target_type, target_id);

GRANT ALL PRIVILEGES ON TABLE reaction TO ojtime;
GRANT USAGE, SELECT ON SEQUENCE reaction_id_seq TO ojtime;
