-- ============================================================================
-- OJ 积分（综合排行）快照表
-- 阶段：144-OJ积分
-- 口径：总分 = 题目分 P + 比赛分 C + 行为分 B - 违规扣分 V；展示值 = round(总分 × scale)
-- 每日全量重算（cron 03:00）幂等覆盖写入；本脚本可重复执行。
-- ============================================================================

CREATE TABLE IF NOT EXISTS oj_rating (
    user_id              bigint PRIMARY KEY,
    problem_score        double precision NOT NULL DEFAULT 0,
    contest_score        double precision NOT NULL DEFAULT 0,
    behavior_score       double precision NOT NULL DEFAULT 0,
    violation_score      double precision NOT NULL DEFAULT 0,
    total_score          double precision NOT NULL DEFAULT 0,
    display_value        bigint           NOT NULL DEFAULT 0,
    window_problem_count integer          NOT NULL DEFAULT 0,
    active_days          integer          NOT NULL DEFAULT 0,
    contest_rating       integer,
    detail_json          text,
    computed_at          timestamp with time zone NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_oj_rating_total ON oj_rating (total_score DESC);
