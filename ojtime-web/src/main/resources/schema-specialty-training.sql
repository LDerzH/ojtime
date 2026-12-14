CREATE TABLE IF NOT EXISTS specialty_training (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_id bigint NOT NULL REFERENCES users(id),
    title varchar(255) NOT NULL,
    description text NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS specialty_stage (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    training_id bigint NOT NULL REFERENCES specialty_training(id) ON DELETE CASCADE,
    position integer NOT NULL,
    title varchar(255) NOT NULL,
    description text NOT NULL DEFAULT '',
    required_ac integer NOT NULL CHECK (required_ac > 0),
    UNIQUE (training_id, position)
);

CREATE TABLE IF NOT EXISTS specialty_stage_problem (
    stage_id bigint NOT NULL REFERENCES specialty_stage(id) ON DELETE CASCADE,
    problem_id bigint NOT NULL REFERENCES problem(id),
    position integer NOT NULL,
    PRIMARY KEY (stage_id, problem_id),
    UNIQUE (stage_id, position)
);

CREATE TABLE IF NOT EXISTS specialty_assignment (
    training_id bigint NOT NULL REFERENCES specialty_training(id),
    clazz_id bigint NOT NULL REFERENCES clazz(id),
    PRIMARY KEY (training_id, clazz_id)
);

CREATE TABLE IF NOT EXISTS specialty_participant (
    training_id bigint NOT NULL,
    user_id bigint NOT NULL REFERENCES users(id),
    clazz_id bigint NOT NULL,
    joined_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (training_id, user_id),
    FOREIGN KEY (training_id, clazz_id) REFERENCES specialty_assignment(training_id, clazz_id)
);
CREATE INDEX IF NOT EXISTS idx_specialty_participant_user ON specialty_participant(user_id);

CREATE TABLE IF NOT EXISTS specialty_progress (
    training_id bigint NOT NULL,
    user_id bigint NOT NULL,
    stage_id bigint NOT NULL REFERENCES specialty_stage(id),
    opened_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    passed_at timestamptz,
    PRIMARY KEY (training_id, user_id, stage_id),
    FOREIGN KEY (training_id, user_id) REFERENCES specialty_participant(training_id, user_id)
);
