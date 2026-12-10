-- 191 · 比赛结束后允许补交（不计入比赛成绩）
--
-- 需求：比赛结束以后仍允许学生提交（已报名/参赛班成员），
--       但补交成绩不计入比赛成绩，只在排名里以「赛内分/赛后分」表示（见 RankingService）。
--
-- 幂等：可重复执行。存量比赛默认 true（= 新行为：结束后可补交）；
--       若某场比赛希望恢复「结束后直接拒绝提交」的老行为，在后台编辑比赛把手关闭即可。

ALTER TABLE contest ADD COLUMN IF NOT EXISTS allow_late_submit boolean NOT NULL DEFAULT true;
