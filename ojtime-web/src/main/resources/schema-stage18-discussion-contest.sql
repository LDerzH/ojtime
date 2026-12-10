-- 阶段18：讨论帖新增「比赛」关联（contest_id）
--
-- 背景：分类强制绑定规则落地——solution 必绑题目、contest 必绑比赛。
--       problem_id 在阶段17已存在；本次仅新增 contest_id 列 + 索引。
-- 幂等：可重复执行；仅新增列与索引，不改动既有数据行。

ALTER TABLE discussion
    ADD COLUMN IF NOT EXISTS contest_id BIGINT REFERENCES contest(id);

CREATE INDEX IF NOT EXISTS idx_discussion_contest ON discussion (contest_id);
