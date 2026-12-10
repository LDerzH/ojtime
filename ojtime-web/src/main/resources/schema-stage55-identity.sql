-- ============================================================
-- OJTime · 阶段55 「身份标识（能否看到别人的真实姓名）」· 迁移脚本
-- 数据库: PostgreSQL 16
--
-- 需求（站长确认）:
--   学生：只能看到「别人的用户名」，看不到真名；
--   教师 / 管理员：保持现状（真名优先，即 realname || username）；
--   看自己：始终显示真名（不受限）。
--
-- 做法:
--   新增两个「身份标识」权限点（代码侧 PermKeys / PermCatalog / RolePermissions 已同步）：
--     identity.teacher —— 教师身份（有则可看他人真名）
--     identity.admin   —— 管理员身份（有则可看他人真名）
--   「能否看他人真名」在后端按查看者的有效权限点裁剪（RealnameMasker +
--   RolePermissions.canSeeRealname），前端保持 realname || username 不变。
--
--   本脚本只做一件「数据」事：给内置角色补权限点，使其天然具备身份标识。
--     * 内置「教师」角色      → 补 identity.teacher
--     * 内置「管理员」角色    → 补 identity.teacher + identity.admin
--
--   「审核组」（预设角色，builtin=false，含 realname.review）：本脚本【不】补 identity。
--     理由：按需求口径，非教师/管理员不应在公开页面看到他人真名；审核人通过
--     /api/realname/** 审核接口（管理接口，不下发裁剪）看真名，不受影响。
--     站长若希望审核人在公开页面也能看真名，可在角色管理页手工勾选「教师身份」。
--   其余预设角色（出题组 / 题解管理员 / 比赛管理员 / 禁私信组）：同样不自动补，
--     按需在角色管理页手工勾选。
--
--   ⚠️ 站点所有者（LDerzH / admin，users.is_owner=true）权限恒为管理员全集，天然含
--     identity.teacher / identity.admin，无需在本脚本处理。
--
-- 幂等: 仅当角色权限点【缺失】对应点时，用 JSON 数组合并去重（UNION 保序不保证，
--       但集合语义正确）后回写；已含则不动，永不覆盖管理员后续手工调整。
--       可重复执行，第二次执行无副作用。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage55-identity.sql
--
-- 回滚:
--   本脚本只「增」不「删」权限点，回滚方式为手工从内置角色 permissions 里移除
--   identity.teacher / identity.admin（或重跑 schema-stage31-role.sql /
--   schema-stage33-role-deny.sql 覆盖回代码预设值）。
--   注意：回滚数据后，代码侧的 RealnameMasker 判定收窄为「谁都没有身份标识」，
--   届时所有非 owner 用户将看不到他人真名（含教师），属预期——代码与数据需一起回退。
-- ============================================================

BEGIN;

-- 1) 内置「教师」角色补 identity.teacher（仅当缺失时，合并去重，保留手工调整）
UPDATE role
SET permissions = (
        SELECT to_jsonb(array(
            SELECT DISTINCT e FROM jsonb_array_elements_text(permissions::jsonb) AS t(e)
            UNION SELECT 'identity.teacher'
        ))
    )::text,
    updated_at = now()
WHERE name = '教师'
  AND builtin = true
  AND permissions NOT LIKE '%identity.teacher%';

-- 2) 内置「管理员」角色补 identity.teacher + identity.admin（仅当缺失时）
UPDATE role
SET permissions = (
        SELECT to_jsonb(array(
            SELECT DISTINCT e FROM jsonb_array_elements_text(permissions::jsonb) AS t(e)
            UNION SELECT 'identity.teacher'
            UNION SELECT 'identity.admin'
        ))
    )::text,
    updated_at = now()
WHERE name = '管理员'
  AND builtin = true
  AND (permissions NOT LIKE '%identity.teacher%' OR permissions NOT LIKE '%identity.admin%');

COMMIT;

-- ------------------------------------------------------------------
-- 3) 校验（可选，人工核对）
-- ------------------------------------------------------------------
-- SELECT name, permissions LIKE '%identity.teacher%' AS has_teacher,
--        permissions LIKE '%identity.admin%'   AS has_admin
-- FROM role WHERE name IN ('学生','教师','管理员','审核组') ORDER BY name;
-- 预期：教师 has_teacher=t/has_admin=f；管理员 has_teacher=t/has_admin=t；
--       学生/审核组两列均为 f。
