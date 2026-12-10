-- ============================================================================
-- schema-train-enhance-batch2.sql —— 训练计划功能增强第二批
-- 功能：5.截止日期+逾期提醒  6.批量顺延  7.导出Excel  8.多版本管理
-- 幂等：可重复执行
-- ============================================================================

-- 5. train_node 表加 deadline 字段（截止日期，可空=无截止）
ALTER TABLE train_node ADD COLUMN IF NOT EXISTS deadline TIMESTAMPTZ;
CREATE INDEX IF NOT EXISTS idx_train_node_deadline ON train_node (plan_id, deadline) WHERE deadline IS NOT NULL;

-- 8. train_plan_student 表加 version_id 字段（绑定的计划版本，null=跟随最新）
ALTER TABLE train_plan_student ADD COLUMN IF NOT EXISTS version_id BIGINT REFERENCES train_plan_version(id) ON DELETE SET NULL;
CREATE INDEX IF NOT EXISTS idx_train_plan_student_version ON train_plan_student (version_id) WHERE version_id IS NOT NULL;

-- 8. train_plan_version 加 node_count 字段（冗余统计）
ALTER TABLE train_plan_version ADD COLUMN IF NOT EXISTS node_count INTEGER;
