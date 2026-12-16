BEGIN;
CREATE TABLE IF NOT EXISTS duel_queue (
    user_id bigint PRIMARY KEY REFERENCES users(id),
    difficulty integer NOT NULL,
    queued_at timestamptz NOT NULL DEFAULT now(),
    heartbeat_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS duel_queue_page (
    user_id bigint NOT NULL REFERENCES duel_queue(user_id) ON DELETE CASCADE,
    ticket uuid NOT NULL,
    heartbeat_at timestamptz NOT NULL DEFAULT now(),
    paused boolean NOT NULL DEFAULT false,
    PRIMARY KEY (user_id, ticket)
);
-- Give existing clients a presence until their next heartbeat or timeout.
INSERT INTO duel_queue_page (user_id, ticket, heartbeat_at)
SELECT user_id, '00000000-0000-0000-0000-000000000000', heartbeat_at FROM duel_queue q
WHERE NOT EXISTS (SELECT FROM duel_queue_page p WHERE p.user_id = q.user_id)
ON CONFLICT DO NOTHING;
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
CREATE TABLE IF NOT EXISTS duel_draft (
    match_id bigint NOT NULL REFERENCES duel_match(id) ON DELETE CASCADE,
    user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    language text NOT NULL,
    code text NOT NULL,
    revision bigint NOT NULL,
    PRIMARY KEY (match_id, user_id)
);
COMMIT;
