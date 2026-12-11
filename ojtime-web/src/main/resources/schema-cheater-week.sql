ALTER TABLE force_notice ALTER COLUMN sender_id DROP NOT NULL;

ALTER TABLE users ADD COLUMN IF NOT EXISTS cheater_until timestamptz;

UPDATE users u
SET cheater_until = last_violation.created_at + interval '168 hours'
FROM (
    SELECT user_id, max(created_at) AS created_at
    FROM anti_ai_violation
    WHERE revoked IS NOT TRUE
    GROUP BY user_id
) last_violation
WHERE u.id = last_violation.user_id
  AND u.flagged_cheater IS TRUE
  AND u.cheater_until IS NULL;
