-- ============================================================
-- OJTime · 阶段2 最小评测闭环 · MVP 核心建表脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 本脚本是 03-数据库设计.sql 的 MVP 子集，字段名/类型与 03 完全一致；
--       仅保留闭环必需的 6 张表，并做如下两处小改动（详见 07 报告）:
--         1) 省略 clazz/clazz_user/problem_tag/problem_tag_ref/contest 等扩展表
--         2) problem_data 增加 UNIQUE(problem_id, version) 以便种子数据幂等插入
-- 幂等: 全部 CREATE TABLE IF NOT EXISTS，可重复执行。
-- ============================================================

-- 用户  permission: 0=学生 10=教师 100=管理员
CREATE TABLE IF NOT EXISTS users (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username       VARCHAR(64)  NOT NULL UNIQUE,
    password_hash  VARCHAR(255) NOT NULL,
    email          VARCHAR(128),
    realname       VARCHAR(64),
    school         VARCHAR(128),
    permission     SMALLINT     NOT NULL DEFAULT 0,
    status         SMALLINT     NOT NULL DEFAULT 0,
    last_login_at  TIMESTAMPTZ,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- 题目  type: normal(普通) / spj(特判)
CREATE TABLE IF NOT EXISTS problem (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    pid         VARCHAR(16) NOT NULL,
    title       VARCHAR(255) NOT NULL,
    difficulty  SMALLINT,
    time_ms     INTEGER NOT NULL DEFAULT 1000,
    memory_kb   INTEGER NOT NULL DEFAULT 262144,
    type        VARCHAR(16) NOT NULL DEFAULT 'normal',
    content     TEXT,
    owner_id    BIGINT REFERENCES users(id),
    is_public   BOOLEAN NOT NULL DEFAULT true,
    deleted     BOOLEAN NOT NULL DEFAULT false,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (pid)
);

-- 题目测试数据包
CREATE TABLE IF NOT EXISTS problem_data (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    problem_id    BIGINT NOT NULL REFERENCES problem(id),
    version       INTEGER NOT NULL DEFAULT 1,
    case_count    INTEGER NOT NULL DEFAULT 0,
    checker_type  VARCHAR(16) NOT NULL DEFAULT 'diff',
    spj_path      VARCHAR(512),
    storage_path  VARCHAR(512) NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (problem_id, version)   -- 较 03 新增，用于种子数据幂等
);

-- 提交记录
CREATE TABLE IF NOT EXISTS record (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    problem_id    BIGINT NOT NULL REFERENCES problem(id),
    contest_id    BIGINT,
    user_id       BIGINT NOT NULL REFERENCES users(id),
    language      VARCHAR(16) NOT NULL DEFAULT 'cpp',
    code_path     VARCHAR(512) NOT NULL,
    status        VARCHAR(16) NOT NULL DEFAULT 'WAITING',
    score         INTEGER NOT NULL DEFAULT 0,
    time_ms       INTEGER,
    memory_kb     INTEGER,
    compiler_msg  TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    judged_at     TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_record_user    ON record(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_record_problem ON record(problem_id);
CREATE INDEX IF NOT EXISTS idx_record_pending ON record(created_at) WHERE status IN ('WAITING','JUDGING');

-- 提交的逐测试点明细
CREATE TABLE IF NOT EXISTS record_case (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    record_id  BIGINT NOT NULL REFERENCES record(id) ON DELETE CASCADE,
    case_idx   INTEGER NOT NULL,
    status     VARCHAR(16) NOT NULL,
    score      INTEGER NOT NULL DEFAULT 0,
    time_ms    INTEGER,
    memory_kb  INTEGER,
    message    VARCHAR(512)
);
CREATE INDEX IF NOT EXISTS idx_record_case_record ON record_case(record_id);

-- 题目标签
CREATE TABLE IF NOT EXISTS problem_tag (
    id     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name   VARCHAR(32) NOT NULL UNIQUE,
    color  VARCHAR(16)
);

-- 题目-标签关联（复合主键）
CREATE TABLE IF NOT EXISTS problem_tag_ref (
    problem_id BIGINT NOT NULL REFERENCES problem(id),
    tag_id     BIGINT NOT NULL REFERENCES problem_tag(id),
    PRIMARY KEY (problem_id, tag_id)
);
