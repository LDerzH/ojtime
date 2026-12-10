-- ============================================================
-- OJTime · 「训练」模块 P1c · 学生端体验 + 教师端干预 · 建表/改表脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 依据: 《训练模块-方案v2-落地优先.md》§7（能力分层）/§8（动机补位）/§5.4（约束/阶梯）
--       + 需求原文《学习计划模块_开发提示词》§7.1（事件类型）/§8（学生端）/§9.1（教师端）
--
-- 本脚本只做「新增表 + 幂等加列」，绝不改动旧 training / training_problem，
-- 也不删除任何既有列/数据。可重复执行（IF NOT EXISTS / DO $$ 守护）。
--
-- 执行方式（VPS 项目根 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -P pager=off \
--     -f ojtime-web/src/main/resources/schema-p1c-plan.sql
--   （执行前务必先 pg_dump 备份到 /home/ubuntu/backups/）
--
-- 回滚:
--   ALTER TABLE node_progress DROP COLUMN IF EXISTS active_seconds,
--       DROP COLUMN IF EXISTS hint_unlock_override,
--       DROP COLUMN IF EXISTS solution_unlock_override;
--   ALTER TABLE plan_instance_node DROP COLUMN IF EXISTS member_id,
--       DROP COLUMN IF EXISTS source, DROP COLUMN IF EXISTS reason,
--       DROP COLUMN IF EXISTS revoked;
--   ALTER TABLE plan_instance DROP COLUMN IF EXISTS extra_practice_problem_id;
--   DROP TABLE IF EXISTS problem_hint;
-- ============================================================

-- 1) 题目提示（problem_hint）----------------------------------------------------
-- 方案 §1.4 / D13：题解存量几乎为空、提示表原本不存在 —— 本表承载「老师手填的阶梯提示」。
-- 语义：一道题可有多级提示（level 1,2,3...），学生按阶梯逐级解锁查看。
--       「题解」仍走既有 solution 表，不在此表。
CREATE TABLE IF NOT EXISTS problem_hint (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    problem_id  BIGINT NOT NULL REFERENCES problem(id),
    level       INTEGER NOT NULL DEFAULT 1,   -- 第几级提示（1 起）
    content     TEXT NOT NULL,
    created_by  BIGINT REFERENCES users(id),  -- 填写老师
    deleted     BOOLEAN NOT NULL DEFAULT false,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_problem_hint_problem
    ON problem_hint (problem_id, level) WHERE deleted = false;

-- 同题同级唯一（未删除的行）：upsert 幂等
CREATE UNIQUE INDEX IF NOT EXISTS uq_problem_hint_problem_level
    ON problem_hint (problem_id, level) WHERE deleted = false;

-- 2) node_progress 增列：有效停留时长 + 教师手动开放（覆盖值）-------------------
-- active_seconds：心跳累计的「有效停留秒数」，供阶梯提示 afterActiveMinutes 使用
--                 （需求 §7.2：不用「首次打开至今」的自然时间）。
-- hint_unlock_override / solution_unlock_override：教师手动开放（覆盖惰性计算结果）。
ALTER TABLE node_progress ADD COLUMN IF NOT EXISTS active_seconds INTEGER NOT NULL DEFAULT 0;
ALTER TABLE node_progress ADD COLUMN IF NOT EXISTS hint_unlock_override INTEGER NOT NULL DEFAULT 0;
ALTER TABLE node_progress ADD COLUMN IF NOT EXISTS solution_unlock_override BOOLEAN NOT NULL DEFAULT false;
-- 最近一次心跳时间（用于心跳节流：两次心跳间隔过短不计时）
ALTER TABLE node_progress ADD COLUMN IF NOT EXISTS last_heartbeat_at TIMESTAMPTZ;

-- 3) plan_instance_node 增列：个人节点（教师手动追加 / 学生选择）-----------------
-- member_id：NULL = 全班节点（模板展开）；非空 = 仅该成员的「个人节点」。
-- source：TEMPLATE（模板展开）/ TEACHER_ADD（教师手动追加）/ STUDENT_CHOICE（学生 2 选 1 加练）。
-- reason：追加原因（可解释性要求，需求 §13）。
-- revoked：撤销标记（软删，不改动其它数据）。
ALTER TABLE plan_instance_node ADD COLUMN IF NOT EXISTS member_id BIGINT REFERENCES plan_member(id);
ALTER TABLE plan_instance_node ADD COLUMN IF NOT EXISTS source VARCHAR(16) NOT NULL DEFAULT 'TEMPLATE';
ALTER TABLE plan_instance_node ADD COLUMN IF NOT EXISTS reason TEXT;
ALTER TABLE plan_instance_node ADD COLUMN IF NOT EXISTS revoked BOOLEAN NOT NULL DEFAULT false;

CREATE INDEX IF NOT EXISTS idx_plan_instance_node_member
    ON plan_instance_node (instance_id, member_id) WHERE revoked = false;

-- 4) plan_instance 增列：加练题（自主选择权「再做一道练习」用）-------------------
ALTER TABLE plan_instance ADD COLUMN IF NOT EXISTS extra_practice_problem_id BIGINT;

-- ============================================================
-- 完
-- ============================================================
