-- ============================================================================
-- schema-train-p4.sql —— 训练模块 P4
--   ① 班级面板：计划内「每学生覆盖」层（全班基础 + 逐人覆盖）
--   ② 意向驱动选题：方向存教师自然语言意向 + AI 分析结果
-- 幂等：可重复执行（IF NOT EXISTS / ADD COLUMN IF NOT EXISTS）。
-- 依赖 schema-train-p1.sql / p2 / p3。
--
-- 新增表：
--   train_student_override  计划内「每学生覆盖」的节点行（按 seq 覆盖；removed=该生删掉此课次）
--   train_student_dir       计划内「每学生」的方向覆盖（可空 = 继承班级方向）
-- 变更：
--   train_direction += intent（教师自然语言意向）、ai_analysis（AI 对意向的解析结果 JSON）
--
-- 说明：
--   * 全班基础方案仍存于 train_node / train_node_problem（不变）。
--   * 学生端有效方案 = 班级基础 ⊕ 该生覆盖（按 seq 合并）；无覆盖的学生 = 纯继承，随班级变更而变。
--   * problems JSON：[{problemId,required,target,sortOrder}]
--   * ai_analysis JSON：{"knowledgePoints":[...],"tagIds":[...],"difficultyMin":n,"difficultyMax":n,"summary":"..."}
-- ============================================================================

CREATE TABLE IF NOT EXISTS train_student_override (
    id         BIGSERIAL PRIMARY KEY,
    plan_id    BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    seq        INTEGER NOT NULL,
    title      VARCHAR(200),
    target     TEXT,
    unlock     VARCHAR(64),
    problems   TEXT,
    removed    BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (plan_id, student_id, seq)
);
CREATE INDEX IF NOT EXISTS idx_train_so_plan_stu ON train_student_override (plan_id, student_id);

CREATE TABLE IF NOT EXISTS train_student_dir (
    plan_id        BIGINT NOT NULL,
    student_id     BIGINT NOT NULL,
    tag_ids        TEXT,
    difficulty_min INTEGER,
    difficulty_max INTEGER,
    description    TEXT,
    intent         TEXT,
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (plan_id, student_id)
);

ALTER TABLE train_direction ADD COLUMN IF NOT EXISTS intent TEXT;
ALTER TABLE train_direction ADD COLUMN IF NOT EXISTS ai_analysis TEXT;
