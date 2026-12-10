-- ============================================================
-- OJTime · 阶段66 「子任务分组计分」· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 需求（站长确认，对标 HydroOJ 的 subtasks）:
--   1) 一道题可配置若干「子任务」，每个子任务包含:
--        id      子任务标识（同题内唯一，用于被依赖引用）
--        score   该子任务满分
--        type    组内计分方式: sum=组内各点得分之和 / min=组内最低点得分 / max=组内最高点得分
--        if      依赖的前置子任务 id 列表; 仅当这些前置子任务「全部满分」时本子任务才计分,
--                否则本子任务得 0
--        cases   本组包含的测试点序号（1 起，与 N.in 的 N 对应）
--   2) 默认回退: 未配置子任务时, 保持阶段62 的「按测试点给分」逻辑
--      （各点 = problem.total_score 平均分配, 余数从后往前逐个 +1 给最后几个点），
--      向后兼容, 绝不破坏。
--   3) 计分: 题目得分 = Σ 各已计分子任务得分; 子任务得分按 type 聚合组内各点得分,
--      且不超过该子任务 score（封顶）。
--   4) 「if」依赖求值顺序: 先算无依赖组, 再按拓扑层级推进（判题内核 SubtaskScorer 负责）;
--      成环配置在保存时被拒绝（400）。
--
-- 改动清单（全部「加列」, 幂等）:
--   problem_data:  subtask_config  text（JSON 数组）—— 子任务配置
--                                NULL / 空 = 未配置 → 回退阶段62 默认规则
--   record_case:   subtask_id      text —— 该测试点所属子任务 id（未分组为 NULL）
--   record:        subtask_results text（JSON 数组）—— 各子任务得分汇总（便于结果页展示）
--
-- 说明:
--   * 用 text 存 JSON（与 project 既有做法一致，如 case_scores / role.permissions），
--     避免 JDBC 对 jsonb 的隐式转换问题。
--   * 与 case_scores 同属「按版本存储」: 重新上传测试数据包会生成新的 problem_data 版本行,
--     新行不继承旧的 subtask_config / case_scores（需重新配置）——与阶段62 case_scores 行为一致。
--
-- 幂等: ADD COLUMN IF NOT EXISTS，可重复执行（第二次执行无副作用）。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage66-subtasks.sql
--
-- 回滚:
--   ALTER TABLE problem_data DROP COLUMN IF EXISTS subtask_config;
--   ALTER TABLE record_case  DROP COLUMN IF EXISTS subtask_id;
--   ALTER TABLE record       DROP COLUMN IF EXISTS subtask_results;
--   注意: 回滚后代码侧需一起回退（否则判题请求字段缺失不影响编译, 但配置会失效）。
-- ============================================================

BEGIN;

-- ------------------------------------------------------------------
-- 1. problem_data：子任务分组配置（JSON 数组，可选）
--    约定：NULL / 空串 = 未配置 → 判题时按 problem.total_score / case_scores
--          的「按测试点给分」默认规则。
--    示例：
--      [
--        {"id":"A","score":30,"type":"sum","if":[],"cases":[1,2,3]},
--        {"id":"B","score":70,"type":"min","if":["A"],"cases":[4,5]}
--      ]
-- ------------------------------------------------------------------
ALTER TABLE problem_data ADD COLUMN IF NOT EXISTS subtask_config text;

-- ------------------------------------------------------------------
-- 2. record_case：该测试点所属子任务 id（未分组为 NULL；客观题/提交答案题同样可为空）
-- ------------------------------------------------------------------
ALTER TABLE record_case ADD COLUMN IF NOT EXISTS subtask_id text;

-- ------------------------------------------------------------------
-- 3. record：各子任务得分汇总（JSON 数组，结果页展示用）
--    示例：[{"id":"A","score":30,"maxScore":30,"eligible":true}, ...]
--    NULL / 空 = 本题未配置子任务（或旧记录）
-- ------------------------------------------------------------------
ALTER TABLE record ADD COLUMN IF NOT EXISTS subtask_results text;

COMMIT;

-- ------------------------------------------------------------------
-- 校验（可选，人工核对）
-- ------------------------------------------------------------------
-- SELECT column_name, data_type FROM information_schema.columns
--  WHERE table_name = 'problem_data' AND column_name = 'subtask_config';
-- SELECT column_name, data_type FROM information_schema.columns
--  WHERE table_name = 'record_case' AND column_name = 'subtask_id';
-- SELECT column_name, data_type FROM information_schema.columns
--  WHERE table_name = 'record' AND column_name = 'subtask_results';
