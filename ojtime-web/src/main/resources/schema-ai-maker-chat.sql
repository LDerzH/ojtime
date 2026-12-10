-- 173：AI 造题「对话式」改造 —— 会话 / 消息表（幂等，PG16）
--
-- 与旧 ai_maker_task（172，一次性任务）并存：旧表保留（历史 + 兼容旧接口），
-- 新功能使用下面的会话/消息模型。
--
-- 语义：
--   * ai_maker_session：一次「多轮对话」。老师与造题 agent 反复讨论，最终（仅当老师
--     明确点「确认并上传」= finalize 后）由 agent 建题；建成后把题号记在本表
--     problem_id / problem_pid 上。
--   * ai_maker_message：会话内的消息（user=老师 / assistant=造题 agent / system=系统事件如
--     「确认上传」）。assistant 内容支持 Markdown。
--
-- 附件：ai_maker_message.attachment_ids 存逗号分隔的 file_object.id（仅作对话参考，不入题库）。

CREATE TABLE IF NOT EXISTS ai_maker_session (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id      bigint NOT NULL REFERENCES users(id),
    username     varchar(64),                       -- 提出人用户名快照
    title        varchar(120),                      -- 会话标题（取首条消息摘要）
    status       varchar(16) NOT NULL DEFAULT 'active',  -- active|closed
    problem_id   bigint,                             -- 建成题目的内部 id（problem.id）
    problem_pid  varchar(16),                        -- 建成题号（problem.pid）
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_ai_maker_session_user ON ai_maker_session(user_id, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_ai_maker_session_created ON ai_maker_session(user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS ai_maker_message (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    session_id     bigint NOT NULL REFERENCES ai_maker_session(id) ON DELETE CASCADE,
    role           varchar(16) NOT NULL,             -- user|assistant|system
    content        text NOT NULL,
    attachment_ids text,                             -- 逗号分隔 file_object.id（可空）
    created_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_ai_maker_message_session ON ai_maker_message(session_id, id);
