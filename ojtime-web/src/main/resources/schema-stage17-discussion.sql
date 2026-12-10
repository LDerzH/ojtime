-- ============================================================
-- OJTime · 阶段17 讨论区 + 题解社区（discussion / discussion_reply）· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 全站讨论 + 每题讨论/题解。MVP 版本，不含点赞/@通知/图片上传/草稿等。
--       discussion.category      分类：notice/help/solution/contest/other（固定枚举）
--       discussion.problem_id    可空，关联题目内部 id（problem.id），用于题目维度讨论/题解
--       discussion.pinned        置顶（列表置顶）
--       discussion.featured      精华
--       discussion.locked        锁定（禁止回复）
--       discussion.views         浏览量（详情页 +1）
--       discussion.deleted       软删（列表/详情过滤）
-- 幂等: CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage17-discussion.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS discussion (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title      VARCHAR(255) NOT NULL,
    content    TEXT,
    category   VARCHAR(16)  NOT NULL DEFAULT 'other',
    problem_id BIGINT       REFERENCES problem(id),
    author_id  BIGINT       REFERENCES users(id),
    pinned     BOOLEAN      NOT NULL DEFAULT false,
    featured   BOOLEAN      NOT NULL DEFAULT false,
    locked     BOOLEAN      NOT NULL DEFAULT false,
    views      INTEGER      NOT NULL DEFAULT 0,
    deleted    BOOLEAN      NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS discussion_reply (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    discussion_id BIGINT      NOT NULL REFERENCES discussion(id),
    content       TEXT,
    author_id     BIGINT      REFERENCES users(id),
    deleted       BOOLEAN     NOT NULL DEFAULT false,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 分类筛选
CREATE INDEX IF NOT EXISTS idx_discussion_category ON discussion (category);
-- 题目维度讨论/题解（problemId 过滤）
CREATE INDEX IF NOT EXISTS idx_discussion_problem ON discussion (problem_id);
-- 列表排序（pinned DESC, created_at DESC）
CREATE INDEX IF NOT EXISTS idx_discussion_created ON discussion (created_at DESC);
-- 帖子回复列表
CREATE INDEX IF NOT EXISTS idx_discussion_reply_discussion ON discussion_reply (discussion_id);
