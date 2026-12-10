-- ============================================================================
-- ⚠️ 已废弃（2026-09-24 · 任务 125「OI 标签库整体替换」）
-- 本文件属于**旧标签体系**（knowledge_tag / problem_tag / problem_tag_ref /
-- problem_knowledge_ref），已被整体替换并备份为 *_bak_tagswap_20260924。
-- **不要再执行本文件**：会重建/改动已废弃的旧表，破坏现行 schema。
-- 现行标签 schema 见迁移脚本：125-A-替换与建表.sql / 125-B-导入新标签库.sql。
-- 仅作历史留档。
-- ============================================================================

-- ============================================================
-- OJTime · 「训练」模块 P1 · 数据地基（一）· 知识点树 · 迁移脚本（幂等）
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 依据: 《训练模块-方案v2-落地优先.md》§5.1（决策 D3）
--
-- 做什么:
--   把存量 263 个扁平 problem_tag 迁进 knowledge_tag 树：
--     * 每个 category（含空 category → other）升为「根节点」（9 个）；
--     * 每个 problem_tag 挂到其 category 根下（263 个子节点）；
--     * problem_tag_ref → problem_knowledge_ref（映射后的知识点）。
--   原 problem_tag / problem_tag_ref 一律保留（继续作展示标签，前端零改）。
--
-- 不丢数据 / 可重复执行 的关键:
--   1) 根节点：以 knowledge_tag.code 判存在（uq_knowledge_tag_code 保证不重复）；
--   2) 子节点：以 knowledge_tag.source_tag_id 判存在（uq_knowledge_tag_source_tag 保证不重复）；
--   3) 关联：ON CONFLICT (problem_id, knowledge_tag_id) DO NOTHING。
--   故本脚本无论执行几次，结果都一致（第二次执行 0 行新增）。
--
-- 执行方式（VPS 项目根 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -P pager=off \
--     -f ojtime-web/src/main/resources/migrate-p1-knowledge.sql
--   （执行前务必先 pg_dump 备份到 /home/ubuntu/backups/；先跑 schema-p1-knowledge.sql 建表）
--
-- 回滚: 见 schema-p1-knowledge.sql 顶部（DROP 三张新表即可；存量表未动）。
-- ============================================================

-- ------------------------------------------------------------------
-- 0) 迁移影响预览（只读，RAISE NOTICE 打印；不改任何数据）
-- ------------------------------------------------------------------
DO $$
DECLARE
    v_tags            int;   -- 存量 problem_tag 总数
    v_roots           int;   -- 将要生成的根节点数（= 去重后的 category 数）
    v_children        int;   -- 将要生成的子节点数（= 存量 tag 数）
    v_active          int;   -- 在用题总数
    v_covered_before  int;   -- 迁移后将有知识点关联的在用题
    v_total_ref       int;   -- 迁移后 problem_knowledge_ref 应有多少行
BEGIN
    SELECT count(*) INTO v_tags   FROM problem_tag;
    SELECT count(DISTINCT CASE WHEN category IS NULL OR category = '' THEN 'other' ELSE category END)
           INTO v_roots FROM problem_tag;
    v_children := v_tags;

    SELECT count(*) INTO v_active FROM problem p WHERE p.deleted = false;
    SELECT count(DISTINCT r.problem_id) INTO v_covered_before
      FROM problem_tag_ref r JOIN problem p ON p.id = r.problem_id AND p.deleted = false;
    SELECT count(*) INTO v_total_ref FROM problem_tag_ref;

    RAISE NOTICE '==== P1 知识点树迁移影响预览 ====';
    RAISE NOTICE '[根节点] 将生成 % 个 category 根节点', v_roots;
    RAISE NOTICE '[子节点] 将迁移 % 个 problem_tag 到各自 category 根下', v_children;
    RAISE NOTICE '[迁移后] knowledge_tag 预计共 % 行（% 根 + % 子）', v_roots + v_children, v_roots, v_children;
    RAISE NOTICE '[题目关联] problem_knowledge_ref 预计 % 行（源自 problem_tag_ref % 行）', v_total_ref, v_total_ref;
    RAISE NOTICE '[覆盖率] 迁移后知识点覆盖 %/% 在用题 = % %%',
        v_covered_before, v_active,
        CASE WHEN v_active > 0 THEN round(100.0 * v_covered_before / v_active, 1) ELSE 0 END;
    RAISE NOTICE '[覆盖缺口] 迁移不会新增覆盖率：无 problem_tag_ref 的 % 道在用题仍无知识点', v_active - v_covered_before;
    RAISE NOTICE '';
END $$;

-- ------------------------------------------------------------------
-- 1) 生成根节点（category → 根，中文分类名，排序按分类标准顺序）
-- ------------------------------------------------------------------
INSERT INTO knowledge_tag (name, code, parent_id, sort, source)
SELECT v.name, v.code, NULL, v.ord, 'category'
FROM (VALUES
    ('basic',     '语法基础',   0),
    ('algorithm', '算法',       1),
    ('dp',        '动态规划',   2),
    ('graph',     '图论',       3),
    ('ds',        '数据结构',   4),
    ('math',      '数学',       5),
    ('string',    '字符串',     6),
    ('source',    '来源 / 赛事', 7),
    ('other',     '其他',       8)
) AS v(code, name, ord)
WHERE NOT EXISTS (
    SELECT 1 FROM knowledge_tag k WHERE k.code = v.code AND k.parent_id IS NULL
);

-- ------------------------------------------------------------------
-- 2) 把存量 problem_tag 逐个挂到其 category 根下（空 category → other 根）
-- ------------------------------------------------------------------
INSERT INTO knowledge_tag (name, parent_id, sort, source, source_tag_id, color)
SELECT t.name,
       COALESCE(root.id, other_root.id),
       0, 'tag', t.id, t.color
FROM problem_tag t
CROSS JOIN (
    SELECT id FROM knowledge_tag WHERE parent_id IS NULL AND code = 'other' LIMIT 1
) other_root
LEFT JOIN knowledge_tag root
       ON root.parent_id IS NULL
      AND root.code = CASE WHEN t.category IS NULL OR t.category = '' THEN 'other' ELSE t.category END
WHERE NOT EXISTS (
    SELECT 1 FROM knowledge_tag k WHERE k.source_tag_id = t.id
);

-- ------------------------------------------------------------------
-- 3) 建立题目 ↔ 知识点关联（problem_tag_ref → problem_knowledge_ref）
-- ------------------------------------------------------------------
INSERT INTO problem_knowledge_ref (problem_id, knowledge_tag_id)
SELECT r.problem_id, k.id
FROM problem_tag_ref r
JOIN knowledge_tag k ON k.source_tag_id = r.tag_id
ON CONFLICT (problem_id, knowledge_tag_id) DO NOTHING;

-- ------------------------------------------------------------------
-- 4) 迁移后复核（只读，RAISE NOTICE）
-- ------------------------------------------------------------------
DO $$
DECLARE
    v_roots     int;
    v_children  int;
    v_ref       int;
    v_active    int;
    v_covered   int;
BEGIN
    SELECT count(*) INTO v_roots    FROM knowledge_tag WHERE parent_id IS NULL AND deleted = false;
    SELECT count(*) INTO v_children FROM knowledge_tag WHERE parent_id IS NOT NULL AND deleted = false;
    SELECT count(*) INTO v_ref      FROM problem_knowledge_ref;
    SELECT count(*) INTO v_active   FROM problem p WHERE p.deleted = false;
    SELECT count(DISTINCT r.problem_id) INTO v_covered
      FROM problem_knowledge_ref r JOIN problem p ON p.id = r.problem_id AND p.deleted = false;

    RAISE NOTICE '==== P1 知识点树迁移 · 复核 ====';
    RAISE NOTICE '[knowledge_tag] 根 % + 子 % = % 行', v_roots, v_children, v_roots + v_children;
    RAISE NOTICE '[problem_knowledge_ref] % 行', v_ref;
    RAISE NOTICE '[覆盖率] %/% 在用题 = % %%', v_covered, v_active,
        CASE WHEN v_active > 0 THEN round(100.0 * v_covered / v_active, 1) ELSE 0 END;
END $$;

-- ============================================================
-- 完
-- ============================================================
