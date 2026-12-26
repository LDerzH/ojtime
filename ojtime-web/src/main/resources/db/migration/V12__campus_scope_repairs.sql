-- Preserve the public audience of legacy public homework.
UPDATE contest
SET audience = 'public'
WHERE kind = 'homework'
  AND homework_audience IS NULL
  AND audience = 'clazz'
  AND is_public;

-- Match the administrator package on both fresh databases and
-- installations with a separately created school administrator role.
WITH school_grants(permission) AS (
    VALUES
        ('campus.manage'),
        ('problem.view.school'), ('record.view.school'),
        ('contest.view.school'), ('training.view.school'),
        ('contest.edit.school'), ('clazz.edit.school'), ('training.edit.school'),
        ('realname.review.school'), ('grade.manage.school'),
        ('stats.view.school'), ('user.view.school'), ('user.manage.school'),
        ('announcement.manage.school'), ('content.moderate.school'),
        ('discuss.moderate.school'), ('solution.moderate.school'),
        ('coin.adjust.school'), ('coin.batch.school'), ('problem.edit.campus')
)
UPDATE role administrator
SET permissions = (
    SELECT jsonb_agg(DISTINCT permission ORDER BY permission)::text
    FROM (
        SELECT jsonb_array_elements_text(administrator.permissions::jsonb) AS permission
        UNION ALL
        SELECT permission FROM school_grants
    ) grants
), updated_at = now()
WHERE administrator.builtin AND administrator.name = '管理员';

-- Fresh installations do not run the one-off campus-roles-recompute script.
UPDATE role teacher
SET permissions = (
    SELECT jsonb_agg(DISTINCT permission ORDER BY permission)::text
    FROM jsonb_array_elements_text(
        teacher.permissions::jsonb || '["realname.review","problem.edit.campus"]'::jsonb
    ) AS grants(permission)
), updated_at = now()
WHERE teacher.builtin AND teacher.name = '教师';
