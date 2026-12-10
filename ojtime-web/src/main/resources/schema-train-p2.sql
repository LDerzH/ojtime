-- ============================================================================
-- schema-train-p2.sql —— 训练模块 P2（学生数据收集 + 周期分析 + 教师待办/总结 + 规则设置）
-- 幂等：可重复执行（IF NOT EXISTS / ADD COLUMN IF NOT EXISTS）。
-- 依赖 schema-train-p1.sql（train_plan / train_node / train_node_problem 等）。
--
-- 新增表：
--   train_setting        教师级规则参数（阈值、分析周期）KV
--   train_teacher_todo   教师待办（分析产出的建议：采纳/忽略）
--   train_summary        教师总结消息（只给教师看）
--   train_analysis_run   分析运行记录（手动/自动）
--   train_plan_version   计划版本快照（采纳→下一课次生效，版本化）
-- 变更：
--   train_plan += version（版本号）、activated_at（生效时间，用于进度推算）
-- ============================================================================

ALTER TABLE train_plan ADD COLUMN IF NOT EXISTS version INTEGER NOT NULL DEFAULT 1;
ALTER TABLE train_plan ADD COLUMN IF NOT EXISTS activated_at TIMESTAMPTZ;

CREATE TABLE IF NOT EXISTS train_setting (
    owner_teacher_id BIGINT NOT NULL,
    setting_key      VARCHAR(64) NOT NULL,
    setting_value    TEXT,
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (owner_teacher_id, setting_key)
);

CREATE TABLE IF NOT EXISTS train_teacher_todo (
    id               BIGSERIAL PRIMARY KEY,
    owner_teacher_id BIGINT NOT NULL,
    plan_id          BIGINT,
    student_id       BIGINT,
    type             VARCHAR(32) NOT NULL,
    title            VARCHAR(200),
    content          TEXT,
    basis            TEXT,
    source           VARCHAR(16) NOT NULL DEFAULT 'rule',
    status           VARCHAR(16) NOT NULL DEFAULT 'pending',
    accept_note      TEXT,
    resolved_at      TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_train_todo_owner  ON train_teacher_todo (owner_teacher_id, status, id);
CREATE INDEX IF NOT EXISTS idx_train_todo_plan   ON train_teacher_todo (plan_id);

CREATE TABLE IF NOT EXISTS train_summary (
    id               BIGSERIAL PRIMARY KEY,
    owner_teacher_id BIGINT NOT NULL,
    plan_id          BIGINT,
    scope            VARCHAR(16),
    clazz_id         BIGINT,
    student_id       BIGINT,
    period_days      INTEGER,
    source           VARCHAR(16) NOT NULL DEFAULT 'rule',
    content          TEXT,
    data_json        TEXT,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_train_summary_owner ON train_summary (owner_teacher_id, id);

CREATE TABLE IF NOT EXISTS train_analysis_run (
    id               BIGSERIAL PRIMARY KEY,
    owner_teacher_id BIGINT NOT NULL,
    plan_id          BIGINT,
    trigger_type     VARCHAR(16) NOT NULL DEFAULT 'manual',
    mode             VARCHAR(16) NOT NULL,
    period_days      INTEGER,
    status           VARCHAR(16) NOT NULL DEFAULT 'ok',
    message          TEXT,
    todo_count       INTEGER NOT NULL DEFAULT 0,
    summary_count    INTEGER NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_train_run_owner ON train_analysis_run (owner_teacher_id, trigger_type, created_at);

CREATE TABLE IF NOT EXISTS train_plan_version (
    id         BIGSERIAL PRIMARY KEY,
    plan_id    BIGINT NOT NULL,
    version    INTEGER NOT NULL,
    reason     VARCHAR(200),
    snapshot   TEXT,
    todo_id    BIGINT,
    created_by BIGINT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_train_planver_plan ON train_plan_version (plan_id, version);
