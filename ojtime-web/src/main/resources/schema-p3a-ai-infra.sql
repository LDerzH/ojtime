-- ============================================================
-- OJTime · P3-A AI 基础设施（ai_task / ai_quota + problem_hint 草稿维度）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 方案 v2 §11。
--   1) ai_task   所有 AI 调用的任务表（PENDING/RUNNING/SUCCESS/FAILED/FALLBACK），
--                相同 input_hash 命中缓存；system/user 提示全文留档（老师可见）。
--   2) ai_quota  每用户每日额度（plan.ai.dailyQuota，0=不限）。
--   3) problem_hint 增列 source/status/ai_task_id/reviewed_*，支持 AI 草稿（DRAFT）审核发布。
-- 幂等: CREATE TABLE/INDEX IF NOT EXISTS + ADD COLUMN IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-p3a-ai-infra.sql
-- 回滚（如需）:
--   DROP TABLE IF EXISTS ai_task;
--   DROP TABLE IF EXISTS ai_quota;
--   ALTER TABLE problem_hint DROP COLUMN IF EXISTS source, DROP COLUMN IF EXISTS status,
--       DROP COLUMN IF EXISTS ai_task_id, DROP COLUMN IF EXISTS reviewed_by,
--       DROP COLUMN IF EXISTS reviewed_at;
-- ============================================================

-- 1) AI 任务表（ai_task）--------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_task (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    task_type     VARCHAR(32)  NOT NULL,                 -- HINT_DRAFT / STUDENT_REPORT ...
    status        VARCHAR(16)  NOT NULL DEFAULT 'PENDING', -- PENDING/RUNNING/SUCCESS/FAILED/FALLBACK
    input_hash    VARCHAR(64)  NOT NULL,                 -- taskType + 规范化输入 的 SHA-256
    input_json    TEXT,                                  -- 规范化输入（匿名，不含姓名/学号）
    system_prompt TEXT,                                  -- system 提示全文（留档）
    user_prompt   TEXT,                                  -- user 提示全文（留档）
    fallback_text TEXT,                                  -- 降级模板文本
    output_text   TEXT,                                  -- 输出（模型产出 / 降级模板）
    provider      VARCHAR(64),                           -- 实际应答 provider 名 / provider kind
    model         VARCHAR(128),                          -- 实际应答模型名
    error_msg     TEXT,                                  -- 失败原因（不回传上游敏感原文）
    requested_by  BIGINT REFERENCES users(id),           -- 发起人
    ref_type      VARCHAR(32),                           -- PROBLEM / STUDENT
    ref_id        BIGINT,                                -- problem.id / users.id
    student_id    BIGINT,                                -- 涉及学生（本地回填/事件记账，不送 AI）
    anon_id       VARCHAR(32),                           -- 送 AI 的匿名 ID
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at    TIMESTAMPTZ,
    finished_at   TIMESTAMPTZ,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 缓存命中：按 (task_type, input_hash) 查最近的 SUCCESS
CREATE INDEX IF NOT EXISTS idx_ai_task_cache ON ai_task (task_type, input_hash);
-- 任务日志：按类型/状态倒序
CREATE INDEX IF NOT EXISTS idx_ai_task_type_status ON ai_task (task_type, status, created_at DESC);
-- 我的任务
CREATE INDEX IF NOT EXISTS idx_ai_task_requester ON ai_task (requested_by, created_at DESC);

-- 2) AI 每日额度（ai_quota）-----------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_quota (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users(id),
    quota_date DATE   NOT NULL,
    used       INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_ai_quota_user_date ON ai_quota (user_id, quota_date);

-- 3) problem_hint：草稿 / 发布维度 ---------------------------------------------
-- source: TEACHER（老师手填）/ AI_REVIEWED（AI 生成，经老师审核）
-- status: DRAFT（学生不可见）/ PUBLISHED（学生可见）
ALTER TABLE problem_hint ADD COLUMN IF NOT EXISTS source VARCHAR(16) NOT NULL DEFAULT 'TEACHER';
ALTER TABLE problem_hint ADD COLUMN IF NOT EXISTS status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED';
ALTER TABLE problem_hint ADD COLUMN IF NOT EXISTS ai_task_id BIGINT;
ALTER TABLE problem_hint ADD COLUMN IF NOT EXISTS reviewed_by BIGINT REFERENCES users(id);
ALTER TABLE problem_hint ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMPTZ;

-- 唯一性只在「已发布」行上约束：允许同题同级同时存在 1 条已发布 + N 条草稿
DROP INDEX IF EXISTS uq_problem_hint_problem_level;
CREATE UNIQUE INDEX IF NOT EXISTS uq_problem_hint_problem_level_pub
    ON problem_hint (problem_id, level) WHERE deleted = false AND status = 'PUBLISHED';

-- 学生端读已发布（HintService）
CREATE INDEX IF NOT EXISTS idx_problem_hint_problem_status
    ON problem_hint (problem_id, status) WHERE deleted = false;
