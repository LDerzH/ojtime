-- ============================================================================
-- schema-train-enhance-batch1.sql —— 训练计划功能增强第一批
-- 功能：1.模板/复制  2.批量操作  3.班级进度看板  4.详细进度统计
-- 幂等：可重复执行
-- ============================================================================

-- 1. train_plan 表加 is_template 字段（模板标记）
ALTER TABLE train_plan ADD COLUMN IF NOT EXISTS is_template BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX IF NOT EXISTS idx_train_plan_template ON train_plan (is_template) WHERE is_template = TRUE;

-- 2. train_plan_student：手动分配到训练计划的学生（班级计划可额外加学生）
CREATE TABLE IF NOT EXISTS train_plan_student (
    id         BIGSERIAL PRIMARY KEY,
    plan_id    BIGINT NOT NULL REFERENCES train_plan(id) ON DELETE CASCADE,
    student_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_train_plan_student_unique ON train_plan_student (plan_id, student_id);
CREATE INDEX IF NOT EXISTS idx_train_plan_student_student ON train_plan_student (student_id);
