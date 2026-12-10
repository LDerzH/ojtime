-- 阶段161：重测历史快照
-- 每次重测（单条 / 整题）在清空旧结果之前，把该记录的旧评测结果 + 逐点明细存档一条。
-- 幂等：可重复执行。
CREATE TABLE IF NOT EXISTS record_judge_history (
  id            bigserial PRIMARY KEY,
  record_id     bigint NOT NULL,
  round         integer NOT NULL,
  status        varchar(16) NOT NULL,
  score         integer NOT NULL DEFAULT 0,
  time_ms       integer,
  memory_kb     integer,
  cases_json    text,
  judged_at     timestamptz,
  archived_at   timestamptz NOT NULL DEFAULT now(),
  operator_id   bigint,
  operator_name varchar(64)
);

CREATE INDEX IF NOT EXISTS idx_rjh_record ON record_judge_history(record_id, id DESC);
