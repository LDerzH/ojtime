-- ============================================================
-- OJTime · 「训练」模块 P1d · 讲义节点（LECTURE）+ 内嵌小问题 · 建表脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 依据: 《训练模块-方案v2-落地优先.md》§5.4 + 《学习计划模块-本土化方案.md》§6.1/§6.2（讲义 DDL 草案）
--       + 需求原文《学习计划模块_开发提示词》§4（节点类型）/§8.2（讲义页）
--
-- 本脚本只做「新增表」，不改动任何既有表/列/数据；可重复执行（IF NOT EXISTS）。
--
-- 执行方式（VPS 项目根 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -P pager=off \
--     -f ojtime-web/src/main/resources/schema-p1d-lecture.sql
--   （执行前务必先 pg_dump 备份到 /home/ubuntu/backups/）
--
-- 回滚:
--   DROP TABLE IF EXISTS plan_quiz_answer;
--   DROP TABLE IF EXISTS lecture;
-- ============================================================

-- 1) 讲义（lecture）-----------------------------------------------------------
-- 方案 §6.1：讲义正文 Markdown（content_markdown）+ 内嵌小问题（questions JSON）。
-- questions JSON 形态（version 1）:
--   {"version":1,"questions":[
--      {"key":"q1","type":"SINGLE","prompt":"…","options":[{"key":"A","text":"…"}],
--       "answer":["A"],"explanation":"…"},
--      {"key":"q2","type":"MULTI", …},
--      {"key":"q3","type":"FILL","answer":["42","四十二"]}
--   ]}
-- 正文用 {{ q1 }} 或 {{ input(1) }} 占位符内嵌小问题；未出现占位符的问题按顺序追加到正文末尾。
CREATE TABLE IF NOT EXISTS lecture (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title            VARCHAR(255) NOT NULL,
    content_markdown TEXT NOT NULL DEFAULT '',   -- 讲义正文（Markdown）
    questions        TEXT,                        -- JSON：内嵌小问题定义（可空 = 无小问题）
    owner_id         BIGINT REFERENCES users(id), -- 创建老师
    deleted          BOOLEAN NOT NULL DEFAULT false,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_lecture_owner ON lecture (owner_id) WHERE deleted = false;

-- 2) 讲义小问题作答（plan_quiz_answer）----------------------------------------
-- 学生 × 节点 × 小问题 的作答记录：记录答案、判对错、次数。
-- 完成规则 ALL_QUESTIONS_CORRECT 真正生效的依据（全部 correct=true → 节点 DONE）。
CREATE TABLE IF NOT EXISTS plan_quiz_answer (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id    BIGINT NOT NULL REFERENCES plan_member(id) ON DELETE CASCADE,
    node_id      BIGINT NOT NULL REFERENCES plan_instance_node(id) ON DELETE CASCADE,
    question_key VARCHAR(64) NOT NULL,
    answer       TEXT,                            -- 学生答案（JSON 数组或原文）
    correct      BOOLEAN NOT NULL DEFAULT false,
    attempts     INTEGER NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 同 (成员, 节点, 问题) 唯一：作答 upsert 幂等
CREATE UNIQUE INDEX IF NOT EXISTS uq_plan_quiz_answer
    ON plan_quiz_answer (member_id, node_id, question_key);

CREATE INDEX IF NOT EXISTS idx_plan_quiz_answer_member_node
    ON plan_quiz_answer (member_id, node_id);

-- ============================================================
-- 完
-- ============================================================
