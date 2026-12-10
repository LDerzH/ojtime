-- ============================================================
-- OJTime · 阶段35 判题超时回收（record.judging_at）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 背景：调度器 JudgeDispatcher 抢单（WAITING → JUDGING）后，只有在判完（finish）
--       时才写结果。若判题线程在运行中假死/OOM（进程不退出、线程卡住），记录会一直
--       停在 JUDGING，而调度器只捞 WAITING，于是永久卡住——阶段60 的「启动自愈」
--       只在服务重启时兜底，覆盖不到运行期。
--
-- 本次为「运行期超时回收」提供判据：
--   record.judging_at —— 抢单时刻（claim 时写 now()，判完保留便于排查）。
--   回收逻辑：status='JUDGING' 且 judging_at 早于「现在 - 阈值」→ 连同 record_case
--   明细一并重置为 WAITING，交由调度器重判。
--
-- 说明：
--   * judging_at 可空：历史 JUDGING 记录（升级前遗留）为 NULL，由启动自愈在重启时
--     一次性恢复；运行期 claim 一定会写入该列，故运行时 JUDGING ⇒ judging_at 非空。
--   * 部分索引仅覆盖 JUDGING 行，回收查询 (status='JUDGING' AND judging_at < X) 走它。
--
-- 幂等: ALTER TABLE ... ADD COLUMN IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage35-judging-timeout.sql
--
-- 回滚:
--   DROP INDEX IF EXISTS idx_record_judging_at;
--   ALTER TABLE record DROP COLUMN IF EXISTS judging_at;
-- ============================================================

-- 1) 抢单时刻（claim 时写 now()；判完保留，便于排查判题耗时）
ALTER TABLE record ADD COLUMN IF NOT EXISTS judging_at timestamp with time zone;

-- 2) 仅覆盖 JUDGING 行的部分索引（超时回收查询命中此索引）
CREATE INDEX IF NOT EXISTS idx_record_judging_at
    ON record (judging_at) WHERE status = 'JUDGING';
