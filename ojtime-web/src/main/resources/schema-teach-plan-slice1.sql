-- 155 教学计划（Slice 1 核心闭环）迁移 SQL
-- 幂等：可重复执行。纯新增（4 表 + 2 列 + 索引），对现有 train_* 结构零破坏。
-- 目标库：ojtime（生产）/ 隔离测试库同构。

-- 1) 教学计划（站点共享模板 / 个人）
CREATE TABLE IF NOT EXISTS teach_plan (
    id          bigserial PRIMARY KEY,
    title       varchar(200) NOT NULL,
    grade_id    bigint,
    term        varchar(32),
    description text,
    owner_id    bigint NOT NULL,
    scope       varchar(16) NOT NULL DEFAULT 'site',
    deleted     boolean NOT NULL DEFAULT false,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);

-- 2) 教学计划的阶段节点（有序）
CREATE TABLE IF NOT EXISTS teach_plan_stage (
    id                  bigserial PRIMARY KEY,
    plan_id             bigint NOT NULL REFERENCES teach_plan(id) ON DELETE CASCADE,
    seq                 integer NOT NULL,
    title               varchar(200) NOT NULL,
    objective           text,
    tag_ids             text,
    difficulty_min      integer,
    difficulty_max      integer,
    lesson_count        integer,
    problems_per_lesson integer,
    pass_rule           text,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    UNIQUE (plan_id, seq)
);

-- 3) 班级挂载教学计划（一个班同时只挂一份）
CREATE TABLE IF NOT EXISTS clazz_teach_plan (
    id                bigserial PRIMARY KEY,
    clazz_id          bigint NOT NULL,
    teach_plan_id     bigint NOT NULL REFERENCES teach_plan(id),
    current_stage_seq integer NOT NULL DEFAULT 1,
    bound_at          timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    UNIQUE (clazz_id)
);

-- 4) 训练与阶段的关联（只加列，不动原结构）
ALTER TABLE train_plan ADD COLUMN IF NOT EXISTS teach_stage_id bigint;
ALTER TABLE train_plan ADD COLUMN IF NOT EXISTS source varchar(16) NOT NULL DEFAULT 'free';
CREATE INDEX IF NOT EXISTS idx_train_plan_teach_stage ON train_plan(teach_stage_id);

-- 5) 阶段通过记录（Slice 2 推进用；Slice 1 先建好）
CREATE TABLE IF NOT EXISTS teach_stage_progress (
    id            bigserial PRIMARY KEY,
    clazz_id      bigint NOT NULL,
    teach_plan_id bigint NOT NULL,
    stage_seq     integer NOT NULL,
    train_plan_id bigint,
    status        varchar(16) NOT NULL DEFAULT 'pending',
    passed_at     timestamptz,
    confirmed_by  bigint,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    UNIQUE (clazz_id, teach_plan_id, stage_seq)
);
