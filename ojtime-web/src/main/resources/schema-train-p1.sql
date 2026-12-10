-- ============================================================================
-- schema-train-p1.sql —— 训练模块 P1 重建（全新，与旧 training / 已删除的 plan 无关）
-- 幂等：可重复执行（IF NOT EXISTS / jsonb 补点去重）。
-- 表：
--   teacher_ai_config   教师个人 AI 配置（apiKey AES-GCM 密文）
--   teacher_ai_grant    站点 AI 授权（Owner/管理员授权教师用站点共享 ai.providers）
--   train_plan          训练计划（草稿/生效/归档）
--   train_direction     计划的方向（标签 + 难度区间 + 说明）
--   train_node          计划节点（第 N 次课）
--   train_node_problem  节点-题目
-- ============================================================================

CREATE TABLE IF NOT EXISTS teacher_ai_config (
    user_id     BIGINT PRIMARY KEY,
    name        VARCHAR(64),
    base_url    VARCHAR(255),
    api_key_enc TEXT,
    model       VARCHAR(128),
    enabled     BOOLEAN NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS teacher_ai_grant (
    user_id    BIGINT PRIMARY KEY,
    granted_by BIGINT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS train_plan (
    id               BIGSERIAL PRIMARY KEY,
    title            VARCHAR(200) NOT NULL,
    owner_teacher_id BIGINT NOT NULL,
    scope            VARCHAR(16) NOT NULL,
    clazz_id         BIGINT,
    student_id       BIGINT,
    status           VARCHAR(16) NOT NULL DEFAULT 'draft',
    deleted          BOOLEAN NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_train_plan_owner   ON train_plan (owner_teacher_id);
CREATE INDEX IF NOT EXISTS idx_train_plan_clazz   ON train_plan (clazz_id);
CREATE INDEX IF NOT EXISTS idx_train_plan_student ON train_plan (student_id);

CREATE TABLE IF NOT EXISTS train_direction (
    plan_id        BIGINT PRIMARY KEY REFERENCES train_plan(id) ON DELETE CASCADE,
    tag_ids        TEXT,
    difficulty_min INTEGER,
    difficulty_max INTEGER,
    description    TEXT,
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS train_node (
    id         BIGSERIAL PRIMARY KEY,
    plan_id    BIGINT NOT NULL REFERENCES train_plan(id) ON DELETE CASCADE,
    seq        INTEGER NOT NULL,
    title      VARCHAR(200),
    target     TEXT,
    unlock     VARCHAR(64) NOT NULL DEFAULT 'none',
    status     VARCHAR(16) NOT NULL DEFAULT 'draft',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_train_node_plan ON train_node (plan_id, seq);

CREATE TABLE IF NOT EXISTS train_node_problem (
    id         BIGSERIAL PRIMARY KEY,
    node_id    BIGINT NOT NULL REFERENCES train_node(id) ON DELETE CASCADE,
    problem_id BIGINT NOT NULL,
    required   BOOLEAN NOT NULL DEFAULT TRUE,
    target     VARCHAR(200),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_train_np_node ON train_node_problem (node_id, sort_order);

-- ----------------------------------------------------------------------------
-- 内置角色幂等补点：教师(id=2) 增 train.manage / train.view.staff；
-- 管理员(id=3) 再增 train.ai.grant。已存在则跳过（不覆盖其它自定义权限）。
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    r RECORD;
    keys TEXT[];
    k TEXT;
    arr JSONB;
BEGIN
    FOR r IN SELECT id, permissions FROM role WHERE id IN (2, 3) LOOP
        arr := COALESCE(NULLIF(r.permissions, '')::jsonb, '[]'::jsonb);
        IF r.id = 2 THEN
            keys := ARRAY['train.manage', 'train.view.staff'];
        ELSE
            keys := ARRAY['train.manage', 'train.view.staff', 'train.ai.grant'];
        END IF;
        FOREACH k IN ARRAY keys LOOP
            IF NOT (arr @> to_jsonb(k)) THEN
                arr := arr || to_jsonb(k);
            END IF;
        END LOOP;
        UPDATE role SET permissions = arr::text, updated_at = now() WHERE id = r.id;
    END LOOP;
END $$;
