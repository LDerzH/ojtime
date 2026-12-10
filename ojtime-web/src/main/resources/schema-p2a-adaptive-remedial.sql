-- ============================================================
-- OJTime · 「训练」模块 P2 第一块 · 自适应规则 + 补救包 + 自动个人节点
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 依据: 《训练模块-方案v2-落地优先.md》§8/§9/§10 + 需求原文 §5.5 / §9.2 / §3.6
--
-- 内容:
--   1) plan_node / plan_instance_node 增列 adaptive_rules（节点级规则 JSON 数组）
--   2) plan_instance_node 增列 ref_tag_id / remedial_round（补救轮次与知识点留痕）
--   3) node_progress 增列 skip_reason / skip_source（自动跳过可解释、可撤销）
--   4) 新表 adaptive_rule（GLOBAL / TAG / INSTANCE / TEMPLATE 作用域规则）
--   5) 新表 remedial_pack（补救包，按知识点 + 难度段）
--   6) 新表 teacher_todo（老师待办，最小可用；本块用于 REMEDIAL_EXHAUSTED）
--   7) 系统设置默认值（管理员可调）
--
-- 幂等: 全部 ADD COLUMN IF NOT EXISTS / CREATE TABLE IF NOT EXISTS / CREATE INDEX IF NOT EXISTS，
--       设置写入 ON CONFLICT DO NOTHING；可重复执行。
--
-- 执行方式（VPS 项目根 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -P pager=off \
--     -f ojtime-web/src/main/resources/schema-p2a-adaptive-remedial.sql
--   （执行前务必先 pg_dump 备份到 /home/ubuntu/backups/）
--
-- 回滚:
--   ALTER TABLE plan_node            DROP COLUMN IF EXISTS adaptive_rules;
--   ALTER TABLE plan_instance_node   DROP COLUMN IF EXISTS adaptive_rules;
--   ALTER TABLE plan_instance_node   DROP COLUMN IF EXISTS ref_tag_id;
--   ALTER TABLE plan_instance_node   DROP COLUMN IF EXISTS remedial_round;
--   ALTER TABLE node_progress        DROP COLUMN IF EXISTS skip_reason;
--   ALTER TABLE node_progress        DROP COLUMN IF EXISTS skip_source;
--   DROP TABLE IF EXISTS teacher_todo;
--   DROP TABLE IF EXISTS remedial_pack;
--   DROP TABLE IF EXISTS adaptive_rule;
-- ============================================================

-- 1) 节点级自适应规则（模板节点 + 实例节点快照）-----------------------------
ALTER TABLE plan_node          ADD COLUMN IF NOT EXISTS adaptive_rules TEXT;
ALTER TABLE plan_instance_node ADD COLUMN IF NOT EXISTS adaptive_rules TEXT;

-- 2) 实例节点留痕：补救目标知识点 / 第几轮（上限判定用）---------------------
ALTER TABLE plan_instance_node ADD COLUMN IF NOT EXISTS ref_tag_id     BIGINT;
ALTER TABLE plan_instance_node ADD COLUMN IF NOT EXISTS remedial_round INTEGER;
CREATE INDEX IF NOT EXISTS idx_plan_instance_node_member_tag
    ON plan_instance_node (member_id, ref_tag_id);

-- 3) 进度：自动跳过原因 / 来源（老师可解释、可撤销）-------------------------
ALTER TABLE node_progress ADD COLUMN IF NOT EXISTS skip_reason TEXT;
ALTER TABLE node_progress ADD COLUMN IF NOT EXISTS skip_source VARCHAR(16);  -- TEACHER / ADAPTIVE

-- 4) 自适应规则表（GLOBAL / TAG / INSTANCE / TEMPLATE）----------------------
CREATE TABLE IF NOT EXISTS adaptive_rule (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    scope_type VARCHAR(16) NOT NULL,                 -- GLOBAL / TAG / INSTANCE / TEMPLATE
    scope_id   BIGINT,                               -- GLOBAL=NULL / knowledge_tag.id / plan_instance.id / plan_template.id
    name       VARCHAR(128),
    rules      TEXT NOT NULL,                        -- JSON 数组：[{trigger,action}, ...]
    enabled    BOOLEAN NOT NULL DEFAULT true,
    sort       INTEGER NOT NULL DEFAULT 0,
    deleted    BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_adaptive_rule_scope
    ON adaptive_rule (scope_type, scope_id) WHERE deleted = false;

-- 5) 补救包 ----------------------------------------------------------------
CREATE TABLE IF NOT EXISTS remedial_pack (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tag_id     BIGINT NOT NULL REFERENCES knowledge_tag(id),
    level      VARCHAR(16) NOT NULL DEFAULT 'STANDARD',  -- BASIC / STANDARD / ADVANCED
    title      VARCHAR(255) NOT NULL,
    nodes      TEXT NOT NULL,                            -- JSON 数组：[{problemId,title,nodeType}]
    source     VARCHAR(16) NOT NULL DEFAULT 'TEACHER',   -- TEACHER / AUTO
    owner_id   BIGINT REFERENCES users(id),
    deleted    BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_remedial_pack_tag
    ON remedial_pack (tag_id, level) WHERE deleted = false;

-- 6) 老师待办（最小可用；本块用于 REMEDIAL_EXHAUSTED）-----------------------
CREATE TABLE IF NOT EXISTS teacher_todo (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    teacher_id       BIGINT REFERENCES users(id),
    instance_id      BIGINT,
    student_id       BIGINT,
    todo_type        VARCHAR(32) NOT NULL,               -- REMEDIAL_EXHAUSTED / ...
    dedup_key        TEXT NOT NULL,                      -- 幂等键（OPEN 唯一）
    title            VARCHAR(255),
    detail           TEXT,                               -- JSON（理由 + 数据）
    suggested_action TEXT,                               -- JSON（一键操作）
    status           VARCHAR(16) NOT NULL DEFAULT 'OPEN',-- OPEN / ACCEPTED / MODIFIED / DISMISSED
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at      TIMESTAMPTZ
);
-- 同一 dedup_key 只允许一条 OPEN（幂等，防止重复堆积）
CREATE UNIQUE INDEX IF NOT EXISTS uq_teacher_todo_open
    ON teacher_todo (dedup_key) WHERE status = 'OPEN';
CREATE INDEX IF NOT EXISTS idx_teacher_todo_instance
    ON teacher_todo (instance_id, status);

-- 7) 系统设置默认值（管理员可调）-------------------------------------------
INSERT INTO system_setting(key, value) VALUES
  ('plan.adaptiveEnabled',          'true'),
  ('plan.remedialMaxRounds',        '2'),
  ('plan.adaptivePracticeCount',    '1'),
  ('plan.remedialAutoAssemble',     'true'),
  ('plan.remedialAutoAssembleSize', '2'),
  ('plan.adaptiveSkipEnabled',      'true')
ON CONFLICT (key) DO NOTHING;

-- ============================================================
-- 完
-- ============================================================
