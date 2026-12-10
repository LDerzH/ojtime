-- 提交「取消成绩」（作废）— 采用「暂存原值 + 覆盖展示字段」方案
-- 取消时：把 status/score/time/memory 暂存到 orig_*，并把展示字段改为 CANCELED/0/null；
-- 恢复时：从 orig_* 还原。这样列表/详情/统计等所有读取处自然显示「已取消」，无需逐处改。
-- 幂等：可重复执行。
ALTER TABLE record ADD COLUMN IF NOT EXISTS canceled BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE record ADD COLUMN IF NOT EXISTS canceled_at TIMESTAMPTZ;
ALTER TABLE record ADD COLUMN IF NOT EXISTS canceled_by BIGINT;
ALTER TABLE record ADD COLUMN IF NOT EXISTS orig_status VARCHAR(16);
ALTER TABLE record ADD COLUMN IF NOT EXISTS orig_score INTEGER;
ALTER TABLE record ADD COLUMN IF NOT EXISTS orig_time_ms INTEGER;
ALTER TABLE record ADD COLUMN IF NOT EXISTS orig_memory_kb INTEGER;
