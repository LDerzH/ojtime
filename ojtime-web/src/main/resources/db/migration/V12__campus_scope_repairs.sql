-- Preserve the public audience of legacy public homework.
UPDATE contest
SET audience = 'public'
WHERE kind = 'homework'
  AND homework_audience IS NULL
  AND audience = 'clazz'
  AND is_public;

-- The built-in administrator should receive the same school grants
-- as the school administrator, plus campus management.
UPDATE role administrator
SET permissions = (
    SELECT jsonb_agg(DISTINCT permission ORDER BY permission)::text
    FROM (
        SELECT jsonb_array_elements_text(administrator.permissions::jsonb) AS permission
        UNION ALL
        SELECT school_permission
        FROM role school
        CROSS JOIN LATERAL jsonb_array_elements_text(school.permissions::jsonb) school_permission
        WHERE school.id = 35 AND school_permission LIKE '%.school'
        UNION ALL
        SELECT 'campus.manage'
    ) grants
), updated_at = now()
WHERE administrator.id = 3;
