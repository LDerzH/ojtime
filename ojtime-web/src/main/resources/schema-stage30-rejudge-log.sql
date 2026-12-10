-- ============================================================
-- OJTime · 阶段30 重测功能（整题重测 + 重测留痕）· 迁移脚本
-- 数据库: PostgreSQL 16
--
-- 背景：此前仅支持「单条提交重测」，且不留任何痕迹。本次补齐：
--   1) 题目维度「整题重测」：把某题全部提交重置为 WAITING 重判；
--   2) 重测留痕：新增 rejudge_log 表，任何形式的重测（单条 / 整题）
--      都写一条记录，可追溯（谁、什么时候、重测了哪道题/哪条、影响几条）；
--   3) record 增加 rejudge_count / last_rejudge_at，详情页可展示「已重测 N 次」。
--
-- 幂等: CREATE TABLE IF NOT EXISTS + ADD COLUMN IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，
--       可重复执行。
-- 执行方式（在 VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage30-rejudge-log.sql
--
-- 回滚:
--   DROP TABLE IF EXISTS rejudge_log;
--   ALTER TABLE record DROP COLUMN IF EXISTS rejudge_count;
--   ALTER TABLE record DROP COLUMN IF EXISTS last_rejudge_at;
-- ============================================================

-- 1) 重测日志表
CREATE TABLE IF NOT EXISTS rejudge_log (
    id             bigint generated always as identity PRIMARY KEY,
    -- 重测范围: record（单条提交）/ problem（整题全部提交）
    scope          varchar(16)  NOT NULL,
    -- 单条重测时为 record_id；整题重测时为 problem_id
    target_id      bigint       NOT NULL,
    -- 关联题目 id（单条重测时也会填，便于按题检索）
    problem_id     bigint       NOT NULL,
    -- 本次实际重置的记录数
    record_count   integer      NOT NULL DEFAULT 0,
    -- 本次跳过的记录数（如判题中 JUDGING 的记录）
    skipped_count  integer      NOT NULL DEFAULT 0,
    -- 操作者
    operator_id    bigint,
    operator_name  varchar(64),
    created_at     timestamp with time zone NOT NULL DEFAULT now()
);

-- 按题查历史（倒序展示）
CREATE INDEX IF NOT EXISTS idx_rejudge_log_problem_created
    ON rejudge_log (problem_id, created_at DESC);

-- 2) record 增加重测计数与最近重测时间
ALTER TABLE record ADD COLUMN IF NOT EXISTS rejudge_count integer NOT NULL DEFAULT 0;
ALTER TABLE record ADD COLUMN IF NOT EXISTS last_rejudge_at timestamp with time zone;
