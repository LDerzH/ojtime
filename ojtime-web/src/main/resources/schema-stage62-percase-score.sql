-- ============================================================
-- OJTime · 阶段62 「按测试点给分」· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 需求（站长确认）:
--   1) 题目新增「总分」字段，默认 100，可单独设置（普通题 / 比赛题通用）。
--   2) 各测试点分数 = 总分平均分配，余数「从后往前逐个 +1」给最后几个点
--      （默认规则下各点之和恰等于总分）。
--        例: 3 个点、总分 100 → 33 + 33 + 34；
--            7 个点、总分 100 → 14,14,14,14,14,15,15（14×5 + 15×2 = 100）。
--   3) 每个测试点分数可单独编辑（显式设置后以设置值为准，允许总和 != 总分）。
--   4) 计分改为按测试点给分：AC 得该点满分，WA/TLE/RE 等得 0；
--      整题得分 = Σ 各点得分（替代原「全过才满分 / 按得分率 ×100」）。
--      * 普通题：record.score = Σ 通过的测试点分数（满分 = problem.total_score）。
--      * 比赛 OI/IOI/LEDO：总分 = Σ 各题得分（按 record.score 相对题目总分折算到
--        contest_problem.score）；ACM 语义不变（解出数 + 罚时）。
--
-- 改动清单（全部「加列」，不改既有列类型；加列均可空或带默认，幂等）:
--   problem:       total_score  整数, NOT NULL DEFAULT 100   —— 题目总分
--   problem_data:  case_scores  text（JSON 数组，如 "[33,33,34]"）—— 每测试点显式分数
--                               NULL / 空 = 用默认规则按 total_score 分配
--   record_case:   max_score   整数, NOT NULL DEFAULT 0       —— 该测试点满分
--                               （record_case.score 语义不变，现为「该点得分」）
--
-- 幂等: ADD COLUMN IF NOT EXISTS，可重复执行（第二次执行无副作用）。
--       total_score / max_score 带 NOT NULL DEFAULT，存量行自动回填默认值。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage62-percase-score.sql
--
-- 回滚:
--   ALTER TABLE problem      DROP COLUMN IF EXISTS total_score;
--   ALTER TABLE problem_data DROP COLUMN IF EXISTS case_scores;
--   ALTER TABLE record_case  DROP COLUMN IF EXISTS max_score;
--   注意: 回滚后代码侧需一起回退（否则判题请求 totalScore 缺列会报错）。
-- ============================================================

BEGIN;

-- ------------------------------------------------------------------
-- 1. problem：题目总分（默认 100）
-- ------------------------------------------------------------------
ALTER TABLE problem ADD COLUMN IF NOT EXISTS total_score integer NOT NULL DEFAULT 100;

-- ------------------------------------------------------------------
-- 2. problem_data：显式设置的各测试点分数（JSON 整数数组，可选）
--    约定：NULL / 空串 = 未显式设置 → 判题时按 problem.total_score 默认规则分配。
--    用 text 存 JSON（与项目既有做法一致，如 role.permissions / objective_answers，
--    避免 JDBC 对 jsonb 的隐式转换问题）。
-- ------------------------------------------------------------------
ALTER TABLE problem_data ADD COLUMN IF NOT EXISTS case_scores text;

-- ------------------------------------------------------------------
-- 3. record_case：该测试点满分（record_case.score 保持为「该点得分」）
-- ------------------------------------------------------------------
ALTER TABLE record_case ADD COLUMN IF NOT EXISTS max_score integer NOT NULL DEFAULT 0;

COMMIT;

-- ------------------------------------------------------------------
-- 校验（可选，人工核对）
-- ------------------------------------------------------------------
-- SELECT column_name, data_type, column_default
--   FROM information_schema.columns
--  WHERE table_name IN ('problem','problem_data','record_case')
--    AND column_name IN ('total_score','case_scores','max_score');
-- SELECT count(*) AS bad_total FROM problem WHERE total_score IS NULL OR total_score < 0;
