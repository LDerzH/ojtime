-- ============================================================
-- OJTime · 阶段7 比赛/作业 + 榜单 · 建表/迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 与 03-数据库设计.sql 对齐（contest / contest_problem / contest_participant），
--       并按阶段7 需求扩展 contest 增加 allow_register / problem_public / deleted。
-- 幂等: 全部 CREATE TABLE IF NOT EXISTS + DROP CONSTRAINT IF EXISTS，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage7.sql
-- ============================================================

-- 比赛/作业
-- kind: contest(比赛) / homework(作业)   rule: ACM(罚时) / OI(总分)
CREATE TABLE IF NOT EXISTS contest (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title          VARCHAR(255) NOT NULL,
    kind           VARCHAR(16) NOT NULL DEFAULT 'contest',
    rule           VARCHAR(8)  NOT NULL DEFAULT 'ACM',
    begin_at       TIMESTAMPTZ,
    end_at         TIMESTAMPTZ,
    lock_at        TIMESTAMPTZ,                            -- 榜单封榜（暂存）
    is_public      BOOLEAN NOT NULL DEFAULT true,          -- 是否公开可参与
    allow_register BOOLEAN NOT NULL DEFAULT false,         -- 是否开放自主报名
    problem_public BOOLEAN NOT NULL DEFAULT false,         -- 题目是否对外公开
    owner_id       BIGINT REFERENCES users(id),
    deleted        BOOLEAN NOT NULL DEFAULT false,         -- 软删除
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 比赛-题目关联（题号 + 分值 + 顺序）
CREATE TABLE IF NOT EXISTS contest_problem (
    contest_id    BIGINT NOT NULL REFERENCES contest(id),
    problem_id    BIGINT NOT NULL REFERENCES problem(id),
    display_order INTEGER NOT NULL DEFAULT 0,
    score         INTEGER NOT NULL DEFAULT 100,
    PRIMARY KEY (contest_id, problem_id)
);

-- 比赛参与者（报名 / 指定用户）
CREATE TABLE IF NOT EXISTS contest_participant (
    contest_id  BIGINT NOT NULL REFERENCES contest(id),
    user_id     BIGINT NOT NULL REFERENCES users(id),
    joined_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (contest_id, user_id)
);

-- record.contest_id 已在 schema-mvp.sql 中建列（阶段2 留空），此处补外键与索引。
-- ON DELETE SET NULL：软删除比赛不会真正删行，此处仅为防御物理删除时保留提交记录。
ALTER TABLE record DROP CONSTRAINT IF EXISTS record_contest_fk;
ALTER TABLE record ADD CONSTRAINT record_contest_fk
    FOREIGN KEY (contest_id) REFERENCES contest(id) ON DELETE SET NULL;
CREATE INDEX IF NOT EXISTS idx_record_contest ON record(contest_id);
