-- ============================================================================
-- ⚠️ 已废弃（2026-09-24 · 任务 125「OI 标签库整体替换」）
-- 本文件属于**旧标签体系**（knowledge_tag / problem_tag / problem_tag_ref /
-- problem_knowledge_ref），已被整体替换并备份为 *_bak_tagswap_20260924。
-- **不要再执行本文件**：会重建/改动已废弃的旧表，破坏现行 schema。
-- 现行标签 schema 见迁移脚本：125-A-替换与建表.sql / 125-B-导入新标签库.sql。
-- 仅作历史留档。
-- ============================================================================

-- ============================================================
-- OJTime · 阶段29 题目标签分类（problem_tag.category）· 迁移脚本
-- 数据库: PostgreSQL 16
--
-- 背景：problem_tag 原有 262 个标签扁平堆放，题库筛选页与题目编辑
--       弹窗均为「一个 262 项的下拉」，无搜索无分组，无法快速定位。
--
-- 本脚本只做「加字段」，不改动 name / id / problem_tag_ref：
--   category 标签分类（VARCHAR(16)，可空），取值白名单见 TagCategories.java：
--     basic      语法基础
--     algorithm  算法
--     dp         动态规划
--     graph      图论
--     ds         数据结构
--     math       数学
--     string     字符串
--     source     来源 / 赛事
--     other      其他
--
-- 归类数据由 57-标签归类明细.csv 生成批量 UPDATE（见本目录 tag-category-data.sql）。
--
-- 幂等: ADD COLUMN IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
-- 执行方式（在 VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage29-tag-category.sql
--
-- 回滚:
--   ALTER TABLE problem_tag DROP COLUMN IF EXISTS category;
-- ============================================================

ALTER TABLE problem_tag ADD COLUMN IF NOT EXISTS category VARCHAR(16);

-- 按分类分组浏览（前端一级下拉 / 分组渲染）
CREATE INDEX IF NOT EXISTS idx_problem_tag_category ON problem_tag (category);
