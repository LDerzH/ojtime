CREATE TABLE IF NOT EXISTS clazz_attendance (
    id bigserial PRIMARY KEY,
    clazz_id bigint NOT NULL REFERENCES clazz(id),
    started_at timestamptz NOT NULL,
    deadline timestamptz NOT NULL,
    network cidr
);

CREATE INDEX IF NOT EXISTS clazz_attendance_history ON clazz_attendance (clazz_id, id DESC);

CREATE TABLE IF NOT EXISTS clazz_attendance_student (
    session_id bigint NOT NULL REFERENCES clazz_attendance(id),
    user_id bigint NOT NULL,
    username text NOT NULL,
    realname text,
    reported_name varchar(60),
    seat varchar(32),
    signed_at timestamptz,
    login_at timestamptz,
    device_id varchar(64),
    ip inet,
    correction varchar(16) CHECK (correction IN ('PRESENT', 'ABSENT')),
    PRIMARY KEY (session_id, user_id)
);

CREATE TABLE IF NOT EXISTS clazz_attendance_leave (
    id bigserial PRIMARY KEY,
    clazz_id bigint NOT NULL REFERENCES clazz(id),
    user_id bigint NOT NULL,
    session_id bigint REFERENCES clazz_attendance(id),
    begins_at timestamptz,
    ends_at timestamptz,
    reason varchar(500) NOT NULL,
    status varchar(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    reviewed_by bigint,
    reviewed_at timestamptz,
    CHECK ((session_id IS NOT NULL AND begins_at IS NULL AND ends_at IS NULL)
        OR (session_id IS NULL AND begins_at IS NOT NULL AND ends_at IS NOT NULL AND begins_at < ends_at))
);

CREATE INDEX IF NOT EXISTS clazz_attendance_leave_lookup ON clazz_attendance_leave (clazz_id, user_id);

CREATE TABLE IF NOT EXISTS clazz_attendance_change (
    id bigserial PRIMARY KEY,
    session_id bigint NOT NULL,
    user_id bigint NOT NULL,
    actor_id bigint NOT NULL,
    action varchar(16) NOT NULL,
    previous_value text,
    new_value text,
    reason text,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY (session_id, user_id) REFERENCES clazz_attendance_student(session_id, user_id)
);
