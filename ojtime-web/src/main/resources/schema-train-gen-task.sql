-- 训练计划 AI 生成任务（异步化，避免 CF 100s 超时 524）
-- 幂等：可重复执行。
CREATE TABLE IF NOT EXISTS train_gen_task (
    id                BIGSERIAL PRIMARY KEY,
    plan_id           BIGINT NOT NULL REFERENCES train_plan(id) ON DELETE CASCADE,
    owner_teacher_id  BIGINT NOT NULL,
    status            VARCHAR(16) NOT NULL DEFAULT 'running',  -- running | done | failed
    mode              VARCHAR(16),                              -- ai | rule | auto
    result_mode       VARCHAR(16),                              -- ai | rule | ai_failed
    suggestions       TEXT,
    error             TEXT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_train_gen_task_plan ON train_gen_task(plan_id);
CREATE INDEX IF NOT EXISTS idx_train_gen_task_owner_status ON train_gen_task(owner_teacher_id, status);

-- 权限（与其它 train 表一致）
ALTER TABLE train_gen_task OWNER TO ojtime;
GRANT ALL ON train_gen_task TO ojtime;
GRANT ALL ON SEQUENCE train_gen_task_id_seq TO ojtime;
