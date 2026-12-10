-- AI 造题 watchdog 兜底：重试次数字段 + stuck 状态（幂等，PG16）
--
-- 给 ai_maker_session 增加：
--   * retry_count：已重试派发次数（watchdog 每 5 分钟检查一次，超过 5 分钟未回复则重试 1 次）
--
-- status 新增取值：stuck（重试后仍卡住，超过 10 分钟未回复且已重试过）

ALTER TABLE ai_maker_session ADD COLUMN IF NOT EXISTS retry_count int NOT NULL DEFAULT 0;
