-- 172：管理页 AI 造题卡片 —— 任务表（幂等）
-- 老师在前端提交造题需求 → 后端建任务 → 调 OpenClaw hook（造题 agent）→ agent 写回进度/结果 → 前端轮询。
--
-- ⚠️ 表名注意：数据库里已存在名为 `ai_task` 的表（P3-A AI 基础设施，schema-p3a-ai-infra.sql，
--    列：task_type/input_hash/output_text/provider/... 供 AI 调用缓存用）。本功能任务表必须另起名，
--    此处用 `ai_maker_task`，避免与之冲突（CREATE TABLE IF NOT EXISTS ai_task 会静默命中旧表而失效）。
CREATE TABLE IF NOT EXISTS ai_maker_task (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         bigint NOT NULL REFERENCES users(id),
    username        varchar(64),                -- 提交者用户名快照
    prompt          text NOT NULL,              -- 老师的原始需求
    status          varchar(16) NOT NULL DEFAULT 'queued',  -- queued|running|done|failed
    result          text,                       -- agent 回填的结果/说明（Markdown）
    problem_id      bigint,                     -- 若成功造题，关联的题目内部 id
    problem_pid     varchar(16),                -- 题号
    error           text,                       -- 失败原因
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_ai_maker_task_user ON ai_maker_task(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ai_maker_task_status ON ai_maker_task(status) WHERE status IN ('queued','running');
CREATE INDEX IF NOT EXISTS idx_ai_maker_task_created ON ai_maker_task(created_at DESC);
