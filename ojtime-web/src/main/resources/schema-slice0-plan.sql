-- ============================================================
-- OJTime · 「训练」模块 Slice 0 · 建表脚本（内部代号 plan，对外名称「训练」）
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 本脚本只新增「训练(plan)」相关表，绝不改动旧 training / training_problem。
--       规则类字段（unlock_rule / complete_rule / constraint_rule / overrides /
--       lesson_calendar / template_snapshot / payload）沿用项目惯例用 TEXT 存 JSON。
-- 幂等: 全部 CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在项目根目录）:
--   source /home/ubuntu/ojtime/db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-slice0-plan.sql
-- 注意: 执行前先 pg_dump 备份到 /home/ubuntu/backups/。
-- ============================================================

-- 1) 训练模板（教师建的可复用骨架）----------------------------------------
CREATE TABLE IF NOT EXISTS plan_template (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title            VARCHAR(255) NOT NULL,
    description      TEXT,
    owner_teacher_id BIGINT REFERENCES users(id),          -- 创建者（教师）
    target_level     VARCHAR(32),                          -- 目标层次（Slice0 仅存不用）
    lesson_count     INTEGER NOT NULL DEFAULT 6,           -- 课次数
    status           VARCHAR(16) NOT NULL DEFAULT 'DRAFT', -- DRAFT / PUBLISHED / ARCHIVED
    deleted          BOOLEAN NOT NULL DEFAULT false,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_plan_template_owner ON plan_template(owner_teacher_id) WHERE deleted = false;

-- 2) 训练阶段（= 课次）------------------------------------------------------
CREATE TABLE IF NOT EXISTS plan_stage (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    template_id  BIGINT NOT NULL REFERENCES plan_template(id),
    lesson_index INTEGER NOT NULL,                         -- 第几课（1 起）
    title        VARCHAR(255),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_plan_stage_template ON plan_stage(template_id, lesson_index);

-- 3) 训练节点（模板侧；一节点=一题/一讲义/一小测，Slice0 只 PRACTICE）------
CREATE TABLE IF NOT EXISTS plan_node (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    template_id     BIGINT NOT NULL REFERENCES plan_template(id),
    stage_id        BIGINT REFERENCES plan_stage(id),
    lesson_index    INTEGER NOT NULL DEFAULT 1,
    sort_order      INTEGER NOT NULL DEFAULT 0,
    node_type       VARCHAR(16) NOT NULL DEFAULT 'PRACTICE',
    ref_id          BIGINT,                                -- PRACTICE/EXAMPLE 时为 problem.id
    title           VARCHAR(255),
    unlock_rule     TEXT,                                  -- JSON，NULL=默认 PREV_NODE_DONE
    complete_rule   TEXT,                                  -- JSON，NULL=按 node_type 默认（PRACTICE=AC）
    constraint_rule TEXT,                                  -- JSON，Slice0 仅存不用
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_plan_node_template ON plan_node(template_id, lesson_index, sort_order);

-- 4) 训练实例（一次下发；下发时对模板做快照）--------------------------------
CREATE TABLE IF NOT EXISTS plan_instance (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    template_id         BIGINT REFERENCES plan_template(id),
    template_snapshot   TEXT,                              -- JSON 快照（含 stages/nodes）
    class_id            BIGINT REFERENCES clazz(id),
    teacher_id          BIGINT REFERENCES users(id),
    lesson_calendar     TEXT,                              -- JSON 字符串数组 ["2026-09-29", ...]
    focus_mode_default  BOOLEAN NOT NULL DEFAULT false,
    status              VARCHAR(16) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE / ARCHIVED
    deleted             BOOLEAN NOT NULL DEFAULT false,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_plan_instance_class ON plan_instance(class_id) WHERE deleted = false;

-- 5) 训练实例节点（模板节点的展开副本）-------------------------------------
CREATE TABLE IF NOT EXISTS plan_instance_node (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    instance_id      BIGINT NOT NULL REFERENCES plan_instance(id),
    template_node_id BIGINT,                               -- 来源 plan_node.id（快照留痕）
    lesson_index     INTEGER NOT NULL DEFAULT 1,
    sort_order       INTEGER NOT NULL DEFAULT 0,
    node_type        VARCHAR(16) NOT NULL DEFAULT 'PRACTICE',
    ref_id           BIGINT,
    title            VARCHAR(255),
    unlock_rule      TEXT,
    complete_rule    TEXT,
    constraint_rule  TEXT,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_plan_instance_node ON plan_instance_node(instance_id, lesson_index, sort_order);
CREATE INDEX IF NOT EXISTS idx_plan_instance_node_ref ON plan_instance_node(ref_id);

-- 6) 训练成员（学生 × 实例）------------------------------------------------
CREATE TABLE IF NOT EXISTS plan_member (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    instance_id   BIGINT NOT NULL REFERENCES plan_instance(id),
    student_id    BIGINT NOT NULL REFERENCES users(id),
    lesson_offset INTEGER NOT NULL DEFAULT 0,              -- 顺延课次（Slice0 仅存不用）
    overrides     TEXT,                                    -- JSON，个体覆盖（Slice0 仅存不用）
    focus_mode    BOOLEAN,                                 -- NULL=按实例默认
    joined_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (instance_id, student_id)
);

-- 7) 节点进度（学生 × 实例节点 的状态机：LOCKED→AVAILABLE→IN_PROGRESS→DONE）--
CREATE TABLE IF NOT EXISTS node_progress (
    id                       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id                BIGINT NOT NULL REFERENCES plan_member(id),
    node_id                  BIGINT NOT NULL REFERENCES plan_instance_node(id),
    node_source              VARCHAR(16) NOT NULL DEFAULT 'INSTANCE',  -- INSTANCE / PERSONAL(预留)
    status                   VARCHAR(16) NOT NULL DEFAULT 'LOCKED',
    first_opened_at          TIMESTAMPTZ,
    completed_at             TIMESTAMPTZ,
    attempt_count            INTEGER NOT NULL DEFAULT 0,
    first_try_ac             BOOLEAN NOT NULL DEFAULT false,
    max_hint_level_unlocked  INTEGER NOT NULL DEFAULT 0,
    max_hint_level_viewed    INTEGER NOT NULL DEFAULT 0,
    solution_viewed          BOOLEAN NOT NULL DEFAULT false,
    solution_viewed_at       TIMESTAMPTZ,
    score                    INTEGER,
    updated_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (member_id, node_id, node_source)
);
CREATE INDEX IF NOT EXISTS idx_node_progress_member ON node_progress(member_id);

-- 8) 学习事件（只追加）-----------------------------------------------------
CREATE TABLE IF NOT EXISTS learning_event (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    student_id  BIGINT,
    instance_id BIGINT,
    node_id     BIGINT,
    problem_id  BIGINT,
    event_type  VARCHAR(32) NOT NULL,                      -- NODE_OPEN / SUBMIT / HINT_VIEW / SOLUTION_VIEW ...
    payload     TEXT,                                      -- JSON
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_learning_event_student  ON learning_event(student_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_learning_event_instance ON learning_event(instance_id, created_at DESC);

-- 9) 幂等闸门（判题事件去重；AC:/AT: 双闸门键）------------------------------
CREATE TABLE IF NOT EXISTS plan_dedup (
    evt_key    TEXT PRIMARY KEY,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 10) 给内置「教师 / 管理员」角色补 plan.* 权限点（幂等）----------------------
-- 说明：本项目「角色 → 权限点」的实际存储是 role.permissions(JSON 数组)，
--       PermKeys / PermCatalog / RolePermissions 三处代码改动不会自动改写既有角色记录，
--       故此处幂等补齐，使现有教师/管理员角色可立即使用「训练」。
--       去重：jsonb_agg(DISTINCT ...)，重复执行不产生重复项。
UPDATE role
SET permissions = (SELECT jsonb_agg(DISTINCT e)
                   FROM jsonb_array_elements_text(
                       permissions::jsonb || '["plan.create","plan.view.staff"]'::jsonb) t(e))::text
WHERE name IN ('教师', '管理员');
