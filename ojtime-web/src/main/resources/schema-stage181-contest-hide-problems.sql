-- 阶段181：比赛期间隐藏题目
ALTER TABLE contest
    ADD COLUMN IF NOT EXISTS hide_problems BOOLEAN NOT NULL DEFAULT true;
