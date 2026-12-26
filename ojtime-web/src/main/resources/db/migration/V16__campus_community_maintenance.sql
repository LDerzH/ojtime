CREATE TABLE IF NOT EXISTS student_community_grant (
    user_id bigint PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    campus_id bigint NOT NULL REFERENCES campus(id) ON DELETE CASCADE,
    solution_review boolean NOT NULL,
    problem_edit boolean NOT NULL
);

UPDATE role r
SET permissions = (
    SELECT jsonb_agg(DISTINCT p ORDER BY p)::text
    FROM jsonb_array_elements_text(r.permissions::jsonb || '["solution.moderate","content.moderate"]'::jsonb) AS g(p)
), updated_at = now()
WHERE r.permissions::jsonb ? 'identity.teacher'
  AND NOT (r.permissions::jsonb @> '["solution.moderate","content.moderate"]'::jsonb);


WITH grants(name, permission) AS (
    VALUES
      ('校区负责人包', 'student.community.assign'), ('清河负责人业务包', 'student.community.assign'),
      ('校区负责人包', 'award.review'), ('清河负责人业务包', 'award.review'),
      ('校级管理员', 'award.review'), ('校级管理员', 'award.review.school'),
      ('管理员', 'award.review'), ('管理员', 'award.review.school')
)
UPDATE role r
SET permissions = (
    SELECT jsonb_agg(DISTINCT p ORDER BY p)::text
    FROM (
        SELECT jsonb_array_elements_text(r.permissions::jsonb) AS p
        UNION ALL
        SELECT permission FROM grants WHERE name = r.name
    ) AS combined
), updated_at = now()
WHERE EXISTS (SELECT 1 FROM grants WHERE name = r.name AND NOT (r.permissions::jsonb ? permission));
