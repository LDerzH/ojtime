ALTER TABLE contest
    ADD COLUMN IF NOT EXISTS screen_switch_monitor boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS screen_switch_limit integer NOT NULL DEFAULT 3;

CREATE TABLE IF NOT EXISTS contest_screen_switch_log (
    id bigserial PRIMARY KEY,
    contest_id bigint NOT NULL REFERENCES contest(id) ON DELETE CASCADE,
    user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    problem_pid varchar(16),
    event_type varchar(24) NOT NULL,
    left_at timestamptz NOT NULL DEFAULT now(),
    returned_at timestamptz,
    duration_ms integer,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_cssl_contest_user_time
    ON contest_screen_switch_log (contest_id, user_id, created_at DESC);
