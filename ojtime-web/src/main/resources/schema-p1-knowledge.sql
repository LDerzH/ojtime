-- ============================================================================
-- ⚠️ 已废弃（2026-09-24 · 任务 125「OI 标签库整体替换」）
-- 本文件属于**旧标签体系**（knowledge_tag / problem_tag / problem_tag_ref /
-- problem_knowledge_ref），已被整体替换并备份为 *_bak_tagswap_20260924。
-- **不要再执行本文件**：会重建/改动已废弃的旧表，破坏现行 schema。
-- 现行标签 schema 见迁移脚本：125-A-替换与建表.sql / 125-B-导入新标签库.sql。
-- 仅作历史留档。
-- ============================================================================

-- ============================================================
-- OJTime · 「训练」模块 P1 · 数据地基（一）· 知识点树 · 建表脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 依据: 《训练模块-方案v2-落地优先.md》§5.1（决策 D3）+ §5.3（决策 D11）
--
-- 设计（与方案一致）:
--   * 只新增 knowledge_tag / knowledge_prerequisite / problem_knowledge_ref 三张表。
--   * 绝不动 problem_tag / problem_tag_ref —— 它们继续作为「展示标签」（前端彩色 chip、
--     题库筛选）使用，前端零改动。
--   * knowledge_tag = 知识点树（承载「前置 / 掌握度 / 补救」语义），与扁平的展示标签分治；
--     迁移阶段由存量 problem_tag 派生（见 migrate-p1-knowledge.sql）。
--
-- 约定（沿用项目惯例）:
--   * 主键 BIGINT GENERATED ALWAYS AS IDENTITY
--   * 时间列 TIMESTAMPTZ NOT NULL DEFAULT now()
--   * 软删 deleted boolean NOT NULL DEFAULT false
--
-- 幂等: 全部 CREATE TABLE / CREATE INDEX IF NOT EXISTS，可重复执行。
--
-- 执行方式（VPS 项目根 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -P pager=off \
--     -f ojtime-web/src/main/resources/schema-p1-knowledge.sql
--   （执行前务必先 pg_dump 备份到 /home/ubuntu/backups/）
--
-- 回滚:
--   DROP TABLE IF EXISTS problem_knowledge_ref;
--   DROP TABLE IF EXISTS knowledge_prerequisite;
--   DROP TABLE IF EXISTS knowledge_tag;
--   （旧 problem_tag / problem_tag_ref 未受影响，无需回滚）
-- ============================================================

-- 1) 知识点树 -----------------------------------------------------------------
CREATE TABLE IF NOT EXISTS knowledge_tag (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- 知识点名（树节点显示名）。根节点用中文分类名（如「动态规划」），
    -- 子节点沿用存量 problem_tag.name。
    name          VARCHAR(64) NOT NULL,
    -- 根节点稳定标识 = 存量 problem_tag.category 代码（basic/algorithm/dp/...）。
    -- 非根节点为 NULL。迁移幂等键之一，也用于「category → 根节点」的稳定映射。
    code          VARCHAR(32),
    -- 展示色（沿用 problem_tag.color，便于前端一致渲染；可空）。
    color         VARCHAR(16),
    -- 父节点；NULL = 根节点。
    parent_id     BIGINT REFERENCES knowledge_tag(id),
    -- 同层展示排序（越小越靠前）。
    sort          INTEGER NOT NULL DEFAULT 0,
    -- 来源标记：category（迁移生成的根）/ tag（迁移生成的子）/ manual（人工新建）。
    source        VARCHAR(16) NOT NULL DEFAULT 'manual',
    -- 迁移来源 problem_tag.id（仅迁移生成的行有值，人工新建为 NULL）。迁移幂等键。
    source_tag_id BIGINT,
    deleted       BOOLEAN NOT NULL DEFAULT false,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 父子关系查询
CREATE INDEX IF NOT EXISTS idx_knowledge_tag_parent ON knowledge_tag (parent_id);

-- 根节点 code 唯一（部分唯一：仅未删除、且有 code 的行）
CREATE UNIQUE INDEX IF NOT EXISTS uq_knowledge_tag_code
    ON knowledge_tag (code) WHERE code IS NOT NULL AND deleted = false;

-- 迁移来源唯一（保证同一 problem_tag 只派生一个 knowledge_tag，迁移可重复执行）
CREATE UNIQUE INDEX IF NOT EXISTS uq_knowledge_tag_source_tag
    ON knowledge_tag (source_tag_id) WHERE source_tag_id IS NOT NULL;

-- 同层同名唯一（幂等迁移与树维护的关键约束；根节点用 COALESCE(parent_id,0) 归一）
CREATE UNIQUE INDEX IF NOT EXISTS uq_knowledge_tag_parent_name
    ON knowledge_tag (COALESCE(parent_id, 0), name) WHERE deleted = false;

-- 2) 知识点前置关系（有向；P1 仅建表，P2 由人工/算法填充）-------------------------
CREATE TABLE IF NOT EXISTS knowledge_prerequisite (
    tag_id              BIGINT NOT NULL REFERENCES knowledge_tag(id),
    prerequisite_tag_id BIGINT NOT NULL REFERENCES knowledge_tag(id),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tag_id, prerequisite_tag_id),
    CONSTRAINT ck_knowledge_prerequisite_self CHECK (tag_id <> prerequisite_tag_id)
);

CREATE INDEX IF NOT EXISTS idx_knowledge_prerequisite_prereq
    ON knowledge_prerequisite (prerequisite_tag_id);

-- 3) 题目 ↔ 知识点关联（独立于展示标签，供掌握度/选题用）--------------------------
-- 结论：不复用 problem_tag_ref。
--   理由：problem_tag_ref 关联的是「展示标签」（前端零改、语义固定）；
--         knowledge_tag 会随 P2 细分（如 dp>背包>01背包）+ 加前置，届时二者必然分叉。
--         分表可各自独立演进，迁移是一次性代价（见 migrate 脚本第 3 步）。
CREATE TABLE IF NOT EXISTS problem_knowledge_ref (
    problem_id        BIGINT NOT NULL REFERENCES problem(id),
    knowledge_tag_id  BIGINT NOT NULL REFERENCES knowledge_tag(id),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (problem_id, knowledge_tag_id)
);

CREATE INDEX IF NOT EXISTS idx_problem_knowledge_ref_tag
    ON problem_knowledge_ref (knowledge_tag_id);

-- ============================================================
-- 完
-- ============================================================
