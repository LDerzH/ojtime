-- ============================================================================
-- schema-train-release.sql —— 训练计划 · 教师主动放行课次
--   教师可以主动解锁下一课次（即使学生上一课次未完成）。
--   支持全班放行 + 单个学生放行 + 撤销。
-- 幂等：可重复执行（IF NOT EXISTS）。
-- 依赖 schema-train-p1.sql ~ p4.sql。
--
-- 新增表：
--   train_node_release  放行记录（全班或单生，解锁到第 seq 课次含）
-- ============================================================================

CREATE TABLE IF NOT EXISTS train_node_release (
    id          BIGSERIAL PRIMARY KEY,
    plan_id     BIGINT NOT NULL,
    student_id  BIGINT,              -- NULL = 全班放行；非空 = 只放行该生
    seq         INTEGER NOT NULL,    -- 放行到第几课次（含）
    released_by BIGINT NOT NULL,
    note        VARCHAR(200),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 幂等唯一：全班（student_id IS NULL）与单个学生分别去重
CREATE UNIQUE INDEX IF NOT EXISTS uq_train_rel_plan_nullseq
    ON train_node_release (plan_id, seq) WHERE student_id IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_train_rel_plan_stu_seq
    ON train_node_release (plan_id, student_id, seq) WHERE student_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_train_rel_plan ON train_node_release (plan_id);
