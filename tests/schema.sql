CREATE TABLE grade (id BIGINT PRIMARY KEY, sort INTEGER NOT NULL, campus_id BIGINT);
CREATE TABLE clazz (
    id BIGINT PRIMARY KEY, name TEXT NOT NULL, deleted BOOLEAN NOT NULL DEFAULT FALSE,
    grade_id BIGINT REFERENCES grade(id), owner_id BIGINT, description TEXT,
    created_at TIMESTAMPTZ, updated_at TIMESTAMPTZ, campus_id BIGINT
);
CREATE TABLE users (id BIGINT PRIMARY KEY, username TEXT NOT NULL, realname TEXT);
CREATE TABLE clazz_member (
    clazz_id BIGINT REFERENCES clazz(id),
    user_id BIGINT REFERENCES users(id),
    PRIMARY KEY (clazz_id, user_id)
);
INSERT INTO grade VALUES (1, 20), (2, 10), (3, 10);
INSERT INTO clazz (id, name, grade_id) VALUES (10, 'A', 1), (20, 'B', 2),
    (30, 'Z', 2), (40, 'AA', 3), (50, '0', NULL);
INSERT INTO users SELECT n, 'student' || n, 'Name ' || n FROM generate_series(1, 7) n;
INSERT INTO clazz_member VALUES (10, 1), (10, 2), (10, 3), (10, 4), (10, 6), (20, 5);
