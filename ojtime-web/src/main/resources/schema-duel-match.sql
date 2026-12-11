BEGIN;
CREATE TABLE IF NOT EXISTS duel_queue (
    user_id bigint PRIMARY KEY REFERENCES users(id),
    difficulty integer NOT NULL,
    queued_at timestamptz NOT NULL DEFAULT now(),
    heartbeat_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS duel_queue_find ON duel_queue (difficulty, queued_at);

CREATE TABLE IF NOT EXISTS duel_match (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    player_a bigint NOT NULL REFERENCES users(id),
    player_b bigint NOT NULL REFERENCES users(id),
    difficulty integer NOT NULL,
    problem_id bigint NOT NULL REFERENCES problem(id),
    started_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    settled_at timestamptz,
    result jsonb,
    CHECK (player_a <> player_b)
);
CREATE INDEX IF NOT EXISTS duel_match_player_a ON duel_match (player_a, id DESC);
CREATE INDEX IF NOT EXISTS duel_match_player_b ON duel_match (player_b, id DESC);
CREATE INDEX IF NOT EXISTS duel_match_unsettled ON duel_match (id) WHERE settled_at IS NULL;

CREATE TABLE IF NOT EXISTS duel_submission (
    match_id bigint NOT NULL REFERENCES duel_match(id),
    record_id bigint PRIMARY KEY REFERENCES record(id),
    submitted_at timestamptz NOT NULL
);
CREATE INDEX IF NOT EXISTS duel_submission_match ON duel_submission (match_id);
COMMIT;
