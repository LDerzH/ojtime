-- 编程题代码草稿（跨设备）：每 (user_id, problem_id, language) 一条
-- 幂等：可重复执行。
CREATE TABLE IF NOT EXISTS code_draft (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    problem_id BIGINT NOT NULL REFERENCES problem(id) ON DELETE CASCADE,
    language   VARCHAR(16) NOT NULL DEFAULT 'cpp',
    code       TEXT NOT NULL DEFAULT '',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS code_draft_user_problem_lang_uk
    ON code_draft(user_id, problem_id, language);
CREATE INDEX IF NOT EXISTS idx_code_draft_user ON code_draft(user_id);

ALTER TABLE code_draft OWNER TO ojtime;
GRANT ALL ON code_draft TO ojtime;
GRANT ALL ON SEQUENCE code_draft_id_seq TO ojtime;
