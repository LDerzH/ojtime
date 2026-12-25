-- 多校区改造 R3：角色权限重算（**上线窗口执行，执行前必须 pg_dump**）
--
-- 原则：只增不删。老权限点一个都不移除，新点按「校区级 / 校级」两档分配给角色。
--   * 教师(2) / 教师plus(18)：只加校区级点（本校区范围内的事）
--   * 校级管理员(35)：加全部 *.school 点（跨校区）
--   * 管理员(3) / owner / 系统号：不动（owner 与系统号恒可跨校区，见 clazz/CampusScope）
--
-- 幂等：用 jsonb 集合去重，重复执行无副作用。
-- 回滚：恢复执行前的 pg_dump；或按下方「回滚」注释里的 SQL 删除新点。

BEGIN;

-- ---------- 1) 教师(2) / 教师plus(18)：校区级点 ----------
WITH teacher_new(key) AS (
    VALUES ('problem.edit.campus')
)
UPDATE role r
SET permissions = (
        SELECT jsonb_agg(DISTINCT v ORDER BY v)::text
        FROM (
            SELECT jsonb_array_elements_text(r.permissions::jsonb) AS v
            UNION ALL
            SELECT key FROM teacher_new
        ) s
    ),
    updated_at = now()
WHERE r.id IN (2, 18);

-- ---------- 2) 校级管理员(35)：全部校级点 ----------
WITH school_new(key) AS (
    VALUES
        ('problem.view.school'), ('record.view.school'),
        ('contest.view.school'), ('training.view.school'),
        ('contest.edit.school'), ('clazz.edit.school'), ('training.edit.school'),
        ('realname.review.school'), ('grade.manage.school'),
        ('stats.view.school'), ('user.view.school'), ('user.manage.school'),
        ('announcement.manage.school'),
        ('content.moderate.school'), ('discuss.moderate.school'), ('solution.moderate.school'),
        ('coin.adjust.school'), ('coin.batch.school'),
        ('problem.edit.campus')
)
UPDATE role r
SET permissions = (
        SELECT jsonb_agg(DISTINCT v ORDER BY v)::text
        FROM (
            SELECT jsonb_array_elements_text(r.permissions::jsonb) AS v
            UNION ALL
            SELECT key FROM school_new
        ) s
    ),
    updated_at = now()
WHERE r.id = 35;

-- ---------- 3) 教师(2)：实名审核下放（站长 2026-12-25 拍板） ----------
-- 教师拿到 realname.review 后，可见范围由 RealnameService 再收窄：
--   * 普通教师（无 clazz.edit.any/.school）→ 只看/只审本人所带班级的学生
--   * 校区级管理者 → 本校区全部；校级（realname.review.school）→ 全部校区
UPDATE role
SET permissions = (
        SELECT jsonb_agg(DISTINCT v ORDER BY v)::text
        FROM (SELECT jsonb_array_elements_text(permissions::jsonb) AS v UNION ALL SELECT 'realname.review') s
    ),
    updated_at = now()
WHERE id = 2;

COMMIT;

-- ---------- 校验 ----------
-- 1) 校级管理员应含 20 个新点中的 19 个（除 campus.manage）：
-- SELECT jsonb_array_length(permissions::jsonb) AS perms,
--        permissions::jsonb ? 'problem.view.school' AS has_school
-- FROM role WHERE id = 35;
-- 2) 教师包不应出现任何 '.school' 点：
-- SELECT count(*) FROM role, jsonb_array_elements_text(permissions::jsonb) k
--  WHERE id = 2 AND k LIKE '%.school';
-- 3) 管理员(3) 已含全部 .school 点（见 RolePermissions.ADMIN_ONLY），未改。

-- ---------- 回滚 ----------
-- 恢复执行前的 pg_dump 最稳；或按点删除：
-- UPDATE role SET permissions = (
--     SELECT jsonb_agg(v)::text FROM jsonb_array_elements_text(permissions::jsonb) v WHERE v NOT LIKE '%.school'
-- ) WHERE id IN (2, 18, 35);
