-- ============================================================
-- OJTime · 阶段10 客观题（objective）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 为支持客观题（单选/填空/多选/多行文本/下拉）判题，
--       problem 表新增客观题标准答案字段：
--         objective_answers  TEXT   存标准答案 JSON，形如
--           {"1": ["A", 2], "3": [["A","C"], 4], ...}
--          其中每题为 [标准答案, 分值]；多选标准答案为数组。
-- 幂等: 全部 ADD COLUMN IF NOT EXISTS，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage10-objective.sql
-- ============================================================

-- 客观题标准答案 JSON（题号 -> [标准答案, 分值]），仅 type='objective' 的题目使用
ALTER TABLE problem ADD COLUMN IF NOT EXISTS objective_answers TEXT;
