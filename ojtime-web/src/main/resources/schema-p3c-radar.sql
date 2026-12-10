-- =============================================================================
-- OJTime · P3-C「缺题雷达 + AI 造题 → 审核 → 入库」迁移（幂等；可重复执行）
--   方案：117-缺题雷达与AI造题-方案.md（站长 2026-09-24 拍板）
--   内容：
--     1) problem_variant 扩展「缺口来源 + 入库」字段（gap_* / t_pid / published_at / regen_count）
--     2) 新表 problem_pid_seq（T 编号原子发号，防重号）
--     3) problem.pid 唯一约束守卫（schema-mvp.sql 已建 UNIQUE (pid)，此处幂等兜底）
--     4) problem_variant.t_pid 唯一索引（额外防重号）
--   回滚：
--     DROP INDEX IF EXISTS uq_problem_variant_tpid;
--     DROP INDEX IF EXISTS idx_problem_variant_gap;
--     DROP TABLE IF EXISTS problem_pid_seq;
--     ALTER TABLE problem_variant DROP COLUMN IF EXISTS gap_tag_id;
--     ALTER TABLE problem_variant DROP COLUMN IF EXISTS gap_difficulty;
--     ALTER TABLE problem_variant DROP COLUMN IF EXISTS gap_reason;
--     ALTER TABLE problem_variant DROP COLUMN IF EXISTS gap_suggest_count;
--     ALTER TABLE problem_variant DROP COLUMN IF EXISTS t_pid;
--     ALTER TABLE problem_variant DROP COLUMN IF EXISTS published_at;
--     ALTER TABLE problem_variant DROP COLUMN IF EXISTS regen_count;
-- =============================================================================

-- ---------------- 1) 变体题：缺口来源 + 入库字段 ----------------

ALTER TABLE problem_variant ADD COLUMN IF NOT EXISTS gap_tag_id        bigint;
ALTER TABLE problem_variant ADD COLUMN IF NOT EXISTS gap_difficulty    integer;
ALTER TABLE problem_variant ADD COLUMN IF NOT EXISTS gap_reason        text;
ALTER TABLE problem_variant ADD COLUMN IF NOT EXISTS gap_suggest_count integer;
ALTER TABLE problem_variant ADD COLUMN IF NOT EXISTS t_pid             varchar(32);
ALTER TABLE problem_variant ADD COLUMN IF NOT EXISTS published_at      timestamptz;
ALTER TABLE problem_variant ADD COLUMN IF NOT EXISTS regen_count       integer DEFAULT 0;

COMMENT ON COLUMN problem_variant.gap_tag_id        IS '触发缺口的知识点 id（缺题雷达造题；可解释「为什么造它」）';
COMMENT ON COLUMN problem_variant.gap_difficulty    IS '触发缺口的难度（1-10）';
COMMENT ON COLUMN problem_variant.gap_reason        IS '触发缺口的理由文字';
COMMENT ON COLUMN problem_variant.gap_suggest_count IS '该缺口当时的建议补题量';
COMMENT ON COLUMN problem_variant.t_pid             IS '入库后的编号（如 T0093）';
COMMENT ON COLUMN problem_variant.published_at      IS '入库时间';
COMMENT ON COLUMN problem_variant.regen_count       IS '打回重造 / 重试次数';

CREATE INDEX IF NOT EXISTS idx_problem_variant_gap ON problem_variant (gap_tag_id, gap_difficulty);

-- t_pid 唯一（额外防重号；允许 NULL）
CREATE UNIQUE INDEX IF NOT EXISTS uq_problem_variant_tpid ON problem_variant (t_pid) WHERE t_pid IS NOT NULL;

-- ---------------- 2) 编号发号器（T 编号原子自增） ----------------

CREATE TABLE IF NOT EXISTS problem_pid_seq (
    prefix     varchar(16) PRIMARY KEY,
    next_val   bigint NOT NULL DEFAULT 0,
    updated_at timestamptz NOT NULL DEFAULT now()
);

COMMENT ON TABLE problem_pid_seq IS '入库题目编号发号器（按前缀原子自增，如 T 前缀 → T0001）';

-- ---------------- 3) problem.pid 唯一约束守卫 ----------------

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'problem_pid_key'
    ) THEN
        BEGIN
            ALTER TABLE problem ADD CONSTRAINT problem_pid_key UNIQUE (pid);
        EXCEPTION WHEN duplicate_table OR duplicate_object THEN
            NULL;
        END;
    END IF;
END $$;
