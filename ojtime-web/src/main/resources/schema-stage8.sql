-- ============================================================
-- OJTime · 阶段8 班级 + 训练题单 + 班级范围参与 · 建表/迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 与 03-数据库设计.sql 对齐（clazz / clazz_user → clazz_member / training / training_problem），
--       并按阶段8 需求扩展：clazz 增加 description / deleted / updated_at；
--       training 增加 is_public / clazz_id / deleted / updated_at；
--       contest 增加 clazz_id（班级范围参与，补阶段7 遗留 TODO）。
-- 幂等: 全部 CREATE TABLE IF NOT EXISTS + ADD COLUMN IF NOT EXISTS，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage8.sql
-- ============================================================

-- 班级（名称 / 创建者教师 / 加入码 / 软删除）
CREATE TABLE IF NOT EXISTS clazz (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name        VARCHAR(128) NOT NULL,
    owner_id    BIGINT NOT NULL REFERENCES users(id),    -- 创建者（教师）
    join_code   VARCHAR(16) UNIQUE,                      -- 加入码（学生凭码加入）
    description TEXT,
    deleted     BOOLEAN NOT NULL DEFAULT false,          -- 软删除
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_clazz_owner  ON clazz(owner_id)  WHERE deleted = false;

-- 班级成员  role: 0=学生 1=教师/助教
CREATE TABLE IF NOT EXISTS clazz_member (
    clazz_id   BIGINT NOT NULL REFERENCES clazz(id),
    user_id    BIGINT NOT NULL REFERENCES users(id),
    role       SMALLINT NOT NULL DEFAULT 0,
    joined_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (clazz_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_clazz_member_user ON clazz_member(user_id);

-- 训练题单  is_public: true=全体可见 / false=仅下发班级(clazz_id)
CREATE TABLE IF NOT EXISTS training (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title       VARCHAR(255) NOT NULL,
    description TEXT,
    owner_id    BIGINT REFERENCES users(id),             -- 创建者（教师）
    is_public   BOOLEAN NOT NULL DEFAULT false,          -- 可见范围：true=全体 false=班级
    clazz_id    BIGINT REFERENCES clazz(id),             -- 下发班级（is_public=false 时生效）
    deleted     BOOLEAN NOT NULL DEFAULT false,          -- 软删除
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_training_owner ON training(owner_id) WHERE deleted = false;
CREATE INDEX IF NOT EXISTS idx_training_clazz ON training(clazz_id) WHERE deleted = false;

-- 训练题单-题目关联（有序）
CREATE TABLE IF NOT EXISTS training_problem (
    training_id  BIGINT NOT NULL REFERENCES training(id),
    problem_id   BIGINT NOT NULL REFERENCES problem(id),
    sort_order   INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (training_id, problem_id)
);

-- contest 扩展：班级范围参与（补阶段7 遗留「班级范围参与」TODO）
ALTER TABLE contest ADD COLUMN IF NOT EXISTS clazz_id BIGINT REFERENCES clazz(id);
CREATE INDEX IF NOT EXISTS idx_contest_clazz ON contest(clazz_id) WHERE deleted = false;
