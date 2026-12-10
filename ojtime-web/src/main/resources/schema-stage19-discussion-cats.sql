-- ============================================================
-- OJTime · 阶段19 讨论分类修正 + 题解独立模块 · 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 一、讨论区分类修正（2 字分类，3 分组；去掉 solution/contest/other）
--     公告与反馈: notice 公告 / bug 反馈
--     学习交流:   help 求助 / algo 算法 / review 复盘 / share 分享
--     自由讨论:   chat 闲聊
--     绑定规则: review 必选比赛(contest_id)；help 可选题目(problem_id)；其余不绑
--     存量映射: notice→notice、help→help、solution→review、contest→review、other→chat
--
-- 二、题解独立模块：新增 solution 表（与讨论区解耦）
--
-- 幂等: CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS + 定向 UPDATE 映射，
--       可重复执行（映射语句对新分类值为无操作）。
-- 执行方式（在 VPS 项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage19-discussion-cats.sql
-- ============================================================

-- ------------------------------------------------------------------
-- 一、讨论区分类存量映射（仅改写旧分类值，不改动其他行）
-- ------------------------------------------------------------------
UPDATE discussion SET category = 'review' WHERE category = 'solution';
UPDATE discussion SET category = 'review' WHERE category = 'contest';
UPDATE discussion SET category = 'chat'   WHERE category = 'other';
-- notice / help / bug / algo / review / share / chat 保持不变

-- ------------------------------------------------------------------
-- 二、题解（独立模块）表结构
-- ------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS solution (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    problem_id BIGINT       NOT NULL REFERENCES problem(id),
    title      VARCHAR(255),
    content    TEXT,
    author_id  BIGINT       REFERENCES users(id),
    views      INTEGER      NOT NULL DEFAULT 0,
    deleted    BOOLEAN      NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- 按题目聚合题解
CREATE INDEX IF NOT EXISTS idx_solution_problem ON solution (problem_id);
-- 列表排序（created_at DESC）
CREATE INDEX IF NOT EXISTS idx_solution_created ON solution (created_at DESC);
