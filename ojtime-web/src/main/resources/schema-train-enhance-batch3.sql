-- ============================================================================
-- schema-train-enhance-batch3.sql —— 训练计划功能增强第三批
-- 功能：9.学习路径推荐  10.知识点标签体系  11.学习日历/打卡  12.排行榜/积分激励
-- 幂等：可重复执行
-- ============================================================================
--
-- 说明（2026-10-16）：
--   本批功能全部复用现有数据（record 提交记录 / problem_tag 知识点关联 /
--   train_node_problem 课次题目 / train_plan_student 参与学生），**不新增业务表**。
--
--   10. 知识点标签体系：复用现有 tag 表（dimension='knowledge'）+ problem_tag 关联表，
--       题目编辑打标签走现有 /api/problems/:id/tags 与知识点树接口，无需新表。
--   12. 排行榜积分：积分实时计算（每题 AC +10，课次完成 +50），
--       积分规则可配置：写入 train_setting KV（setting_key = points.perAc / points.perLesson）。
--
--   故本迁移仅确保必要索引存在（性能），并可选写入默认积分配置。
-- ============================================================================

-- 性能：按 user_id + created_at 聚合（打卡日历 / 积分统计）
CREATE INDEX IF NOT EXISTS idx_record_user_created ON record (user_id, created_at);

-- 性能：按 user_id + problem_id + status（AC 判定 / 知识点统计）
CREATE INDEX IF NOT EXISTS idx_record_user_problem_status ON record (user_id, problem_id, status);

-- 默认积分规则（KV；不存在才插入，幂等）
INSERT INTO train_setting (owner_teacher_id, setting_key, setting_value)
SELECT 0, 'points.perAc', '10'
WHERE NOT EXISTS (SELECT 1 FROM train_setting WHERE owner_teacher_id = 0 AND setting_key = 'points.perAc');

INSERT INTO train_setting (owner_teacher_id, setting_key, setting_value)
SELECT 0, 'points.perLesson', '50'
WHERE NOT EXISTS (SELECT 1 FROM train_setting WHERE owner_teacher_id = 0 AND setting_key = 'points.perLesson');
