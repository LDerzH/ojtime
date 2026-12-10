-- ============================================================
-- OJTime · 阶段23 私信 / 答疑（pm_message）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 任意登录用户之间一对一私信；题目下可「向老师提问」（带题目引用的私信）。
--       pm_message.from_id    发件人 users.id
--       pm_message.to_id      收件人 users.id
--       pm_message.content    正文（TEXT）
--       pm_message.problem_id 可空，关联题目内部 id（problem.id），用于「题目答疑」引用
--       pm_message.read_at    已读时间（NULL=未读）
--       pm_message.created_at 发送时间
--       —— 会话不做独立 thread 表：按无序对 (least(from,to), greatest(from,to)) 分组。
-- 索引:
--       (from_id, created_at desc)  我发出的（会话聚合）
--       (to_id, read_at)            我的未读统计
--       (to_id, created_at desc)    我收到的（会话聚合）
-- 幂等: CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage23-pm.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS pm_message (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    from_id    BIGINT      NOT NULL REFERENCES users(id),
    to_id      BIGINT      NOT NULL REFERENCES users(id),
    content    TEXT        NOT NULL,
    problem_id BIGINT      NULL,
    read_at    TIMESTAMPTZ NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_pm_from_created ON pm_message (from_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_pm_to_read      ON pm_message (to_id, read_at);
CREATE INDEX IF NOT EXISTS idx_pm_to_created   ON pm_message (to_id, created_at DESC);
