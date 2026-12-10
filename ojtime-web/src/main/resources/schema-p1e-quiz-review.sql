-- ============================================================
-- OJTime · 「训练」模块 P1.5 · 小测 QUIZ + 订正 REVIEW + 题解访问控制 · 建表脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 依据: 《训练模块-方案v2-落地优先.md》§12 P1.5 + 需求原文 §4（节点类型）/§5.2-5.4（规则）/
--       §8.5（订正机制）/§9.2
--
-- 本脚本只做「新增表」，不改动任何既有表/列/数据；可重复执行（IF NOT EXISTS）。
-- 说明：订正 REVIEW 复用既有 plan_instance_node(member_id/source/reason/revoked)，
--       不新建 personal_node 表；小测得分写既有 node_progress.score。
--
-- 执行方式（VPS 项目根 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -P pager=off \
--     -f ojtime-web/src/main/resources/schema-p1e-quiz-review.sql
--   （执行前务必先 pg_dump 备份到 /home/ubuntu/backups/）
--
-- 回滚:
--   DROP TABLE IF EXISTS plan_quiz_problem;
--   DROP TABLE IF EXISTS plan_quiz;
-- ============================================================

-- 1) 小测（plan_quiz）----------------------------------------------------------
-- 组卷：一份小测 = 多道题（客观题 / 编程题均可）+ 每题分值 + 总分。
-- QUIZ 节点的 ref_id 指向本表 id。
CREATE TABLE IF NOT EXISTS plan_quiz (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title       VARCHAR(255) NOT NULL,
    description TEXT,
    total_score INTEGER NOT NULL DEFAULT 100,   -- 满分（= 各题 points 之和；默认 100）
    owner_id    BIGINT REFERENCES users(id),    -- 创建老师
    deleted     BOOLEAN NOT NULL DEFAULT false,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_plan_quiz_owner ON plan_quiz (owner_id) WHERE deleted = false;

-- 2) 小测题目（plan_quiz_problem）----------------------------------------------
-- 一道题在某份小测中的位置与分值；order 决定展示顺序。
CREATE TABLE IF NOT EXISTS plan_quiz_problem (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    quiz_id    BIGINT NOT NULL REFERENCES plan_quiz(id) ON DELETE CASCADE,
    problem_id BIGINT NOT NULL REFERENCES problem(id),
    sort_order INTEGER NOT NULL DEFAULT 0,
    points     INTEGER NOT NULL DEFAULT 0,     -- 该题分值（0 = 按均分回填）
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_plan_quiz_problem_quiz ON plan_quiz_problem (quiz_id, sort_order, id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_plan_quiz_problem ON plan_quiz_problem (quiz_id, problem_id);

-- 3) 常用配置项登记（幂等；值由 SystemSettingService 读取，未配置时用代码默认）
--    仅登记键与默认值，不覆盖管理员已改的值。
INSERT INTO system_setting(key, value) VALUES
    ('plan.quizPassScore', '60'),
    ('plan.reviewOffsetLessons', '2')
ON CONFLICT (key) DO NOTHING;

-- ============================================================
-- 完
-- ============================================================
