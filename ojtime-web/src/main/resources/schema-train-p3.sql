-- ============================================================================
-- schema-train-p3.sql —— 训练模块 P3（阶段考试 + 版本回滚）
-- 幂等：可重复执行（IF NOT EXISTS）。
-- 依赖 schema-train-p1.sql / schema-train-p2.sql。
--
-- 新增表：
--   train_exam   阶段考试（考试草稿 / 已创建比赛 id / 复盘内容 / 下一阶段计划 / 状态）
--
-- 说明：
--   * problems      JSON：题目列表 [{problemId,score,displayOrder}]
--   * difficulty_ratio JSON：{"easy":40,"medium":40,"hard":20}
--   * weak_points   JSON：学情依据（薄弱知识点 + 卡点题）
--   * suggestions   JSON：生成时的提示（题量不足等）
--   * review        JSON：考后复盘（排名 / 得分分布 / 各题通过率 / 薄弱知识点）
--   * next_plan     JSON：下一阶段计划草稿（summary + actions）
-- ============================================================================

CREATE TABLE IF NOT EXISTS train_exam (
    id                BIGSERIAL PRIMARY KEY,
    plan_id           BIGINT,
    owner_teacher_id  BIGINT NOT NULL,
    title             VARCHAR(200),
    scope             VARCHAR(16),                 -- class | student
    clazz_id          BIGINT,
    student_id        BIGINT,
    mode              VARCHAR(16) NOT NULL DEFAULT 'rule',   -- ai | rule
    status            VARCHAR(24) NOT NULL DEFAULT 'draft',  -- draft | created | reviewed | archived
    total_score       INTEGER NOT NULL DEFAULT 100,
    duration_minutes  INTEGER NOT NULL DEFAULT 120,
    difficulty_ratio  TEXT,
    lesson_seq        INTEGER,
    problems          TEXT,
    weak_points       TEXT,
    contest_id        BIGINT,
    contest_kind      VARCHAR(16),                 -- contest | homework
    exam_rule         VARCHAR(16),                 -- ACM | OI | IOI | LEDO
    suggestions       TEXT,
    review            TEXT,
    next_plan         TEXT,
    next_plan_applied BOOLEAN NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_train_exam_owner ON train_exam (owner_teacher_id, id);
CREATE INDEX IF NOT EXISTS idx_train_exam_plan  ON train_exam (plan_id);
CREATE INDEX IF NOT EXISTS idx_train_exam_contest ON train_exam (contest_id);
