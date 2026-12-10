-- ============================================================
-- OJTime · 阶段67 「客观题作答草稿（跨设备同步）」· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
--
-- 背景:
--   客观题（problem.type=objective）的学生作答草稿此前只存在浏览器 localStorage
--   （键 oj-objective-draft:<user>:<pid>），换设备/换浏览器就丢失。
--   本次改为「服务端存储」：进入题目页优先读服务端草稿，localStorage 仅作离线兜底；
--   提交成功后清除草稿。
--
-- 改动清单（新增一张表，幂等）:
--   objective_draft  —— 每 (user_id, problem_id) 一条，存该生该题的最新作答草稿
--     answers     text  —— JSON 对象，形如 {"1":"A","2":["A","C"]}（题号→答案；多选为数组）
--     updated_at  timestamptz —— 最近保存时间
--   唯一约束 (user_id, problem_id) 保证「本人唯一」，天然是并发/覆盖策略的收敛点。
--
-- 说明:
--   * answers 用 text 存 JSON（与项目既有做法一致：case_scores / subtask_config / role.permissions），
--     避免 JDBC 对 jsonb 的隐式转换问题。
--   * 未登录（无 JWT）不允许写：接口 /api/objective-drafts/** 走 anyRequest().authenticated() 默认登录闸门；
--     前端在未登录时降级回 localStorage。
--   * 教师/管理员前端不生成草稿（不需要）；后端接口本身不区分角色，仍允许（无害）。
--
-- 幂等: CREATE TABLE IF NOT EXISTS + CREATE INDEX IF NOT EXISTS，可重复执行。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage67-objective-draft.sql
--
-- 回滚:
--   DROP TABLE IF EXISTS objective_draft;
--   （代码侧一并回退：删除 com.ojtime.web.objective 包与前端草稿同步逻辑。）
-- ============================================================

CREATE TABLE IF NOT EXISTS objective_draft (
    id          bigint generated always as identity PRIMARY KEY,
    user_id     bigint      NOT NULL REFERENCES users(id)   ON DELETE CASCADE,
    problem_id  bigint      NOT NULL REFERENCES problem(id) ON DELETE CASCADE,
    answers     text        NOT NULL DEFAULT '{}',
    updated_at  timestamp with time zone NOT NULL DEFAULT now(),
    CONSTRAINT objective_draft_user_problem_uk UNIQUE (user_id, problem_id)
);

CREATE INDEX IF NOT EXISTS idx_objective_draft_user ON objective_draft (user_id);
