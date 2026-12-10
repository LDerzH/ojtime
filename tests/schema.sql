CREATE TABLE clazz (id BIGINT PRIMARY KEY, name TEXT NOT NULL, deleted BOOLEAN NOT NULL DEFAULT FALSE);
CREATE TABLE users (id BIGINT PRIMARY KEY, username TEXT NOT NULL, realname TEXT);
CREATE TABLE clazz_member (
    clazz_id BIGINT REFERENCES clazz(id),
    user_id BIGINT REFERENCES users(id),
    PRIMARY KEY (clazz_id, user_id)
);
INSERT INTO clazz VALUES (10, 'A', FALSE), (20, 'B', FALSE);
INSERT INTO users SELECT n, 'student' || n, 'Name ' || n FROM generate_series(1, 7) n;
INSERT INTO clazz_member VALUES (10, 1), (10, 2), (10, 3), (10, 4), (10, 6), (20, 5);
