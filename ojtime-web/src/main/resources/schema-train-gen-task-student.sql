-- 训练生成任务：支持「学生个人方案生成」（kind=student）
-- 幂等：可重复执行。
ALTER TABLE train_gen_task ADD COLUMN IF NOT EXISTS student_id BIGINT;
ALTER TABLE train_gen_task ADD COLUMN IF NOT EXISTS kind VARCHAR(16) NOT NULL DEFAULT 'plan';  -- plan | student
ALTER TABLE train_gen_task ADD COLUMN IF NOT EXISTS params TEXT;  -- 生成参数快照（JSON）
