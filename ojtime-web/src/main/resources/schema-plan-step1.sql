-- ============================================================
-- OJTime · 「个性化学习规划」第一步（B1 地基）建表/改表脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 依据: 《2026-11-11-第一步技术方案.md》§2.1~2.9 + 站长 10 项拍板决策
--
-- 幂等：全部 IF NOT EXISTS / DO $$ 守护，可重复执行（回归连续跑两遍零报错）。
-- 枚举一律 VARCHAR + CHECK（全库 0 个 pg enum，保持一致）。
-- 外键：引用 users 用 ON DELETE CASCADE（同 code_draft 风格）；
--       引用 problem/clazz/kp 默认 NO ACTION（主表走软删，学习轨迹不级联删）。
--
-- 本文件分区：
--   【A】第一步启用：record/solution/problem 三个加列 + 10 张新表
--       （kp、kp_prereq、problem_kp、class_kp_taught、student_kp、
--         student_kp_log、task_group、task_item、problem_gap、student_kp_solve）
--   【B】第二、三步预留（整段注释，第一步不执行；problem_aid 按决策 1 已被
--       solution.is_official + problem.hint_text 替代，永不启用，仅留档）
--
-- 回滚（隔离库直接 DROP DATABASE；生产回滚见执行报告）:
--   ALTER TABLE record DROP COLUMN IF EXISTS aid_level_at_submit;
--   ALTER TABLE solution DROP COLUMN IF EXISTS is_official;
--   ALTER TABLE problem DROP COLUMN IF EXISTS hint_text;
--   DROP TABLE IF EXISTS student_kp_solve, problem_gap, task_item, task_group,
--       student_kp_log, student_kp, class_kp_taught, problem_kp, kp_prereq, kp CASCADE;
-- ============================================================

-- ============================================================
-- 【A】第一步启用
-- ============================================================

-- ---------------- A0. 现有表加列（决策 1、方案 §1.3/§1.4） ----------------

-- A0-1 record：提交创建时的最高帮助等级（第一步恒为 none，第二步帮助体系上线后写真实等级）
ALTER TABLE record ADD COLUMN IF NOT EXISTS aid_level_at_submit VARCHAR(8) NOT NULL DEFAULT 'none';
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_record_aid_level') THEN
        ALTER TABLE record ADD CONSTRAINT ck_record_aid_level
            CHECK (aid_level_at_submit IN ('none','hint','ai','solution'));
    END IF;
END$$;
COMMENT ON COLUMN record.aid_level_at_submit IS '提交创建时该生该题已用过的最高帮助等级，写入后不改；none/hint/ai/solution；第一步恒 none';

-- A0-2 solution：官方题解标记（一题最多一条官方题解，部分唯一索引兜底）
ALTER TABLE solution ADD COLUMN IF NOT EXISTS is_official BOOLEAN NOT NULL DEFAULT false;
CREATE UNIQUE INDEX IF NOT EXISTS uq_solution_official
    ON solution(problem_id) WHERE is_official AND deleted = false;
COMMENT ON COLUMN solution.is_official IS '官方题解标记；true 且 status=approved 的题解供第二步学生端「题解」按钮使用';

-- A0-3 problem：思路提示（一题一个单值，空=无提示；第二步后台 AI 生成回写）
ALTER TABLE problem ADD COLUMN IF NOT EXISTS hint_text TEXT;
COMMENT ON COLUMN problem.hint_text IS '思路提示文本（一题一个）；空表示暂无提示';

-- ---------------- A1. 知识点与前置（方案 §2.1） ----------------

CREATE TABLE IF NOT EXISTS kp (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(64)  NOT NULL,
    sort_order  INTEGER      NOT NULL DEFAULT 0,
    deleted     BOOLEAN      NOT NULL DEFAULT false,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_kp_name UNIQUE (name)
);
COMMENT ON TABLE kp IS '学习规划·知识点（独立于 tag 表的精编清单，目标 40~60 个）';

CREATE TABLE IF NOT EXISTS kp_prereq (
    id              BIGSERIAL PRIMARY KEY,
    kp_id           BIGINT NOT NULL REFERENCES kp(id),
    prereq_kp_id    BIGINT NOT NULL REFERENCES kp(id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_kp_prereq UNIQUE (kp_id, prereq_kp_id),
    CONSTRAINT ck_kp_prereq_self CHECK (kp_id <> prereq_kp_id)
);
CREATE INDEX IF NOT EXISTS idx_kp_prereq_kp ON kp_prereq(kp_id);
CREATE INDEX IF NOT EXISTS idx_kp_prereq_pre ON kp_prereq(prereq_kp_id);
COMMENT ON TABLE kp_prereq IS '知识点前置关系（有向边：kp_id 依赖 prereq_kp_id）；环检测在应用层保存时 DFS';

-- ---------------- A2. 题目标注（方案 §2.2） ----------------

CREATE TABLE IF NOT EXISTS problem_kp (
    id          BIGSERIAL PRIMARY KEY,
    problem_id  BIGINT NOT NULL REFERENCES problem(id),
    kp_id       BIGINT NOT NULL REFERENCES kp(id),
    level       VARCHAR(8) NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_problem_kp_problem UNIQUE (problem_id),
    CONSTRAINT ck_problem_kp_level CHECK (level IN ('basic','adv'))
);
CREATE INDEX IF NOT EXISTS idx_problem_kp_kp_level ON problem_kp(kp_id, level);
COMMENT ON TABLE problem_kp IS '题目→知识点标注，一题一点（uq 保证）；basic=基础 / adv=提高；未标注的题不进推题';

-- ---------------- A3. 上课勾选（方案 §2.3） ----------------

CREATE TABLE IF NOT EXISTS class_kp_taught (
    id          BIGSERIAL PRIMARY KEY,
    class_id    BIGINT NOT NULL REFERENCES clazz(id),
    kp_id       BIGINT NOT NULL REFERENCES kp(id),
    taught_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    operator_id BIGINT NOT NULL REFERENCES users(id),
    CONSTRAINT uq_class_kp_taught UNIQUE (class_id, kp_id)
);
CREATE INDEX IF NOT EXISTS idx_class_kp_taught_kp ON class_kp_taught(kp_id);
COMMENT ON TABLE class_kp_taught IS '班级已讲授知识点；重复勾选幂等（uq 冲突时刷新 taught_at/operator_id）';

-- ---------------- A4. 学生掌握状态（方案 §2.4，核心） ----------------

CREATE TABLE IF NOT EXISTS student_kp (
    id              BIGSERIAL PRIMARY KEY,
    student_id      BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kp_id           BIGINT NOT NULL REFERENCES kp(id),
    state           VARCHAR(16) NOT NULL DEFAULT 'unlearned',
    solved          INTEGER NOT NULL DEFAULT 0,
    solved_adv      INTEGER NOT NULL DEFAULT 0,
    fail_streak     INTEGER NOT NULL DEFAULT 0,
    retest_due_at   TIMESTAMPTZ,
    state_since     TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_student_kp UNIQUE (student_id, kp_id),
    CONSTRAINT ck_student_kp_state CHECK (state IN ('unlearned','learning','retest','mastered')),
    CONSTRAINT ck_student_kp_nonneg CHECK (solved >= 0 AND solved_adv >= 0 AND fail_streak >= 0)
);
CREATE INDEX IF NOT EXISTS idx_student_kp_student_state ON student_kp(student_id, state);
CREATE INDEX IF NOT EXISTS idx_student_kp_kp_state ON student_kp(kp_id, state);
COMMENT ON TABLE student_kp IS '每生每点一行；unlearned 未学/learning 学习中/retest 待复测/mastered 掌握；无行语义=unlearned，写时懒建';

CREATE TABLE IF NOT EXISTS student_kp_log (
    id             BIGSERIAL PRIMARY KEY,
    student_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kp_id          BIGINT NOT NULL REFERENCES kp(id),
    from_state     VARCHAR(16),
    to_state       VARCHAR(16) NOT NULL,
    submission_id  BIGINT REFERENCES record(id),
    operator_id    BIGINT REFERENCES users(id),
    reason         VARCHAR(32),
    note           TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_student_kp_log_to CHECK (to_state IN ('unlearned','learning','retest','mastered')),
    CONSTRAINT ck_student_kp_log_from CHECK (from_state IS NULL
        OR from_state IN ('unlearned','learning','retest','mastered'))
);
CREATE INDEX IF NOT EXISTS idx_student_kp_log_student_kp
    ON student_kp_log(student_id, kp_id, created_at);
COMMENT ON TABLE student_kp_log IS '四态变化日志；from_state 允许 NULL（首次建行）；reason=judge/teach/manual/init/batch_init/open/retest_fail';

-- ---------------- A5. 任务组（方案 §2.5，核心） ----------------

CREATE TABLE IF NOT EXISTS task_group (
    id           BIGSERIAL PRIMARY KEY,
    student_id   BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    finished_at  TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- 同一学生同时只能有一个未完成任务组（应用咨询锁之外的硬约束双保险）
CREATE UNIQUE INDEX IF NOT EXISTS uq_task_group_open
    ON task_group(student_id) WHERE finished_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_task_group_student_created
    ON task_group(student_id, created_at);
COMMENT ON TABLE task_group IS '学习规划任务组；部分唯一索引保证每生最多一个进行中组';

CREATE TABLE IF NOT EXISTS task_item (
    id          BIGSERIAL PRIMARY KEY,
    group_id    BIGINT NOT NULL REFERENCES task_group(id) ON DELETE CASCADE,
    problem_id  BIGINT NOT NULL REFERENCES problem(id),
    kp_id       BIGINT NOT NULL REFERENCES kp(id),
    is_retest   BOOLEAN NOT NULL DEFAULT false,
    status      VARCHAR(16) NOT NULL DEFAULT 'todo',
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at TIMESTAMPTZ,
    CONSTRAINT ck_task_item_status CHECK (status IN ('todo','ac','given_up'))
);
CREATE INDEX IF NOT EXISTS idx_task_item_group ON task_item(group_id);
CREATE INDEX IF NOT EXISTS idx_task_item_problem ON task_item(problem_id);
COMMENT ON TABLE task_item IS '组内题目；todo/ac/given_up；ac 为终态，之后任何提交/帮助不再改变它';

-- ---------------- A6. 缺题登记（方案 §2.6；第一步只写不展示，决策 8） ----------------

CREATE TABLE IF NOT EXISTS problem_gap (
    id             BIGSERIAL PRIMARY KEY,
    kp_id          BIGINT NOT NULL REFERENCES kp(id),
    level          VARCHAR(8) NOT NULL,
    student_count  INTEGER NOT NULL DEFAULT 1,
    status         VARCHAR(8) NOT NULL DEFAULT 'open',
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    closed_at      TIMESTAMPTZ,
    CONSTRAINT ck_problem_gap_level CHECK (level IN ('basic','adv')),
    CONSTRAINT ck_problem_gap_status CHECK (status IN ('open','closed'))
);
-- 仅 open 态按 (kp, level) 唯一；closed 历史可多条
CREATE UNIQUE INDEX IF NOT EXISTS uq_problem_gap_open
    ON problem_gap(kp_id, level) WHERE status = 'open';
CREATE INDEX IF NOT EXISTS idx_problem_gap_status ON problem_gap(status);
COMMENT ON TABLE problem_gap IS '缺题登记，按(kp,难度)合并 open 记录；第一步只写不展示，看板缺口列表第三步做';

-- ---------------- A7. 计数幂等台账（方案 §2.8，站长拍板建的第 15 张表） ----------------

CREATE TABLE IF NOT EXISTS student_kp_solve (
    id            BIGSERIAL PRIMARY KEY,
    student_id    BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    problem_id    BIGINT NOT NULL REFERENCES problem(id),
    kp_id         BIGINT NOT NULL REFERENCES kp(id),
    level         VARCHAR(8) NOT NULL,
    submission_id BIGINT NOT NULL REFERENCES record(id),
    counted       BOOLEAN NOT NULL DEFAULT true,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_student_kp_solve UNIQUE (student_id, problem_id),
    CONSTRAINT ck_student_kp_solve_level CHECK (level IN ('basic','adv'))
);
CREATE INDEX IF NOT EXISTS idx_student_kp_solve_kp ON student_kp_solve(kp_id);
COMMENT ON TABLE student_kp_solve IS '「自己做出」计数台账：一题一生只入账一次，重测/重复回调靠 uq 幂等；可由本表重算对账 solved/solved_adv';

-- ---------------- 属主/授权（同 schema-code-draft.sql 风格） ----------------
DO $$
DECLARE t TEXT;
BEGIN
    FOREACH t IN ARRAY ARRAY[
        'kp','kp_prereq','problem_kp','class_kp_taught','student_kp','student_kp_log',
        'task_group','task_item','problem_gap','student_kp_solve']
    LOOP
        EXECUTE format('ALTER TABLE %I OWNER TO ojtime', t);
        EXECUTE format('GRANT ALL ON %I TO ojtime', t);
        EXECUTE format('GRANT ALL ON SEQUENCE %I_id_seq TO ojtime', t);
    END LOOP;
END$$;

-- ============================================================
-- 【B】第二、三步预留表（第一步不启用，整段注释保留；部署时不执行）
-- ============================================================
-- 说明：决策 1 已拍板「不建 problem_aid」，改由 A0-2/A0-3 两个加列承载，
--       故 problem_aid 仅作设计留档，后续批次也不会执行。
--
-- -- B1. problem_aid（已否决，留档；勿执行）
-- CREATE TABLE IF NOT EXISTS problem_aid (
--     id                BIGSERIAL PRIMARY KEY,
--     problem_id        BIGINT NOT NULL REFERENCES problem(id),
--     hint              TEXT,
--     solution          TEXT,
--     solution_reviewed BOOLEAN NOT NULL DEFAULT false,
--     created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
--     updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
--     CONSTRAINT uq_problem_aid_problem UNIQUE (problem_id)
-- );
--
-- -- B2. 帮助使用记录（第二步帮助体系）
-- CREATE TABLE IF NOT EXISTS help_use (
--     id          BIGSERIAL PRIMARY KEY,
--     student_id  BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
--     problem_id  BIGINT NOT NULL REFERENCES problem(id),
--     kind        VARCHAR(8) NOT NULL,
--     created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
--     CONSTRAINT ck_help_use_kind CHECK (kind IN ('hint','ai','solution'))
-- );
-- CREATE INDEX IF NOT EXISTS idx_help_use_student_problem ON help_use(student_id, problem_id);
--
-- -- B3. AI 看代码记录（第二步）
-- CREATE TABLE IF NOT EXISTS ai_review (
--     id          BIGSERIAL PRIMARY KEY,
--     student_id  BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
--     problem_id  BIGINT NOT NULL REFERENCES problem(id),
--     code_hash   VARCHAR(64) NOT NULL,
--     result      TEXT NOT NULL,
--     created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
--     CONSTRAINT uq_ai_review_hash UNIQUE (student_id, problem_id, code_hash)
-- );
--
-- -- B4. AI 调用台账（第二、三步）
-- CREATE TABLE IF NOT EXISTS ai_call (
--     id          BIGSERIAL PRIMARY KEY,
--     purpose     VARCHAR(24) NOT NULL,
--     provider    VARCHAR(32),
--     model       VARCHAR(64),
--     tokens      INTEGER,
--     ok          BOOLEAN NOT NULL,
--     student_id  BIGINT REFERENCES users(id),
--     created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
-- );
-- CREATE INDEX IF NOT EXISTS idx_ai_call_purpose ON ai_call(purpose, created_at);
--
-- -- B5. AI 出题草稿（第三步）
-- CREATE TABLE IF NOT EXISTS problem_draft (
--     id           BIGSERIAL PRIMARY KEY,
--     kp_id        BIGINT NOT NULL REFERENCES kp(id),
--     level        VARCHAR(8) NOT NULL,
--     payload_json TEXT NOT NULL,
--     check_report TEXT,
--     status       VARCHAR(16) NOT NULL DEFAULT 'pending',
--     created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
--     updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
--     CONSTRAINT ck_problem_draft_status
--         CHECK (status IN ('pending','review','approved','rejected','deleted'))
-- );

-- ============================================================
-- 完
-- ============================================================
