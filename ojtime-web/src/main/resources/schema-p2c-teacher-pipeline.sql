-- ============================================================
-- P2 第三块（P2c）· 教师待办 / 预警 / 自动分组 / 下一期计划 / 覆盖度 / 周报
--   1) teacher_todo 扩展：风险分级 + 低风险自动生效时间 + 是否自动生效
--   2) 新表 plan_group（自动分组）
--   3) plan_template 扩展：来源实例 + 来源标记（GENERATED）
--   4) 系统设置默认值（plan.warn.* / plan.group.* / plan.coverage.* / plan.nextPlan.*）
--
-- 幂等：全部 ADD COLUMN IF NOT EXISTS / CREATE TABLE IF NOT EXISTS /
--       CREATE INDEX IF NOT EXISTS；设置写入 ON CONFLICT DO NOTHING；可重复执行。
--
-- 执行方式（VPS 项目根 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -P pager=off \
--     -f ojtime-web/src/main/resources/schema-p2c-teacher-pipeline.sql
--   （执行前务必先 pg_dump 备份到 /home/ubuntu/backups/）
--
-- 回滚:
--   ALTER TABLE teacher_todo DROP COLUMN IF EXISTS risk;
--   ALTER TABLE teacher_todo DROP COLUMN IF EXISTS auto_apply_at;
--   ALTER TABLE teacher_todo DROP COLUMN IF EXISTS auto_applied;
--   ALTER TABLE plan_template DROP COLUMN IF EXISTS source_instance_id;
--   ALTER TABLE plan_template DROP COLUMN IF EXISTS origin;
--   DROP TABLE IF EXISTS plan_group;
--   DELETE FROM system_setting WHERE key LIKE 'plan.warn.%' OR key LIKE 'plan.group.%'
--     OR key LIKE 'plan.coverage.%' OR key LIKE 'plan.nextPlan.%';
-- ============================================================

-- 1) 老师待办扩展（风险分级 + 自动生效）-------------------------------------
ALTER TABLE teacher_todo ADD COLUMN IF NOT EXISTS risk          VARCHAR(16);          -- LOW / HIGH
ALTER TABLE teacher_todo ADD COLUMN IF NOT EXISTS auto_apply_at TIMESTAMPTZ;          -- 低风险到点自动生效
ALTER TABLE teacher_todo ADD COLUMN IF NOT EXISTS auto_applied  BOOLEAN NOT NULL DEFAULT false;
CREATE INDEX IF NOT EXISTS idx_teacher_todo_auto_apply
    ON teacher_todo (auto_apply_at) WHERE status = 'OPEN' AND risk = 'LOW';

-- 2) 自动分组表 -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS plan_group (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    instance_id BIGINT NOT NULL REFERENCES plan_instance(id),
    name        VARCHAR(64) NOT NULL,
    tier        VARCHAR(16),                 -- ADVANCED / STANDARD / NOVICE
    member_ids  TEXT,                        -- JSON 数组（plan_member.id）
    strategy    VARCHAR(32) NOT NULL DEFAULT 'MASTERY',  -- MASTERY / MANUAL
    avg_score   INTEGER,                     -- 组平均掌握度（快照）
    status      VARCHAR(16) NOT NULL DEFAULT 'DRAFT',    -- DRAFT / CONFIRMED / ARCHIVED
    detail      TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_plan_group_instance ON plan_group (instance_id, status);

-- 3) 训练模板扩展（下一期计划草案来源）-------------------------------------
ALTER TABLE plan_template ADD COLUMN IF NOT EXISTS source_instance_id BIGINT;  -- 「基于本期生成」
ALTER TABLE plan_template ADD COLUMN IF NOT EXISTS origin VARCHAR(24);          -- MANUAL / GENERATED

-- 4) 系统设置默认值（管理员可调）-------------------------------------------
INSERT INTO system_setting(key, value) VALUES
  ('plan.warn.enabled',              'true'),
  ('plan.warn.stuckActiveMinutes',   '45'),
  ('plan.warn.inactiveDays',         '7'),
  ('plan.warn.copyAcSeconds',        '120'),
  ('plan.warn.copySimilarity',       '0.85'),
  ('plan.warn.behindLessons',        '1'),
  ('plan.warn.lowRiskAutoApplyHours','24'),
  ('plan.group.minSize',             '2'),
  ('plan.group.maxGroups',           '3'),
  ('plan.coverage.minFill',          '3'),
  ('plan.nextPlan.maxNodes',         '12'),
  ('plan.nextPlan.difficultySpread', '1')
ON CONFLICT (key) DO NOTHING;

-- ============================================================
-- 完
-- ============================================================
