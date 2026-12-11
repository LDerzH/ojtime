-- Preserve existing built-in role capabilities while separating their permission keys.
WITH grants AS (
    SELECT r.id, p.key
    FROM role r
    CROSS JOIN (VALUES
        ('record.score.manage','record.view.staff',false),
        ('force.notice.send','message.send',false),
        ('force.notice.all','message.send',true),
        ('antiai.view','system.setting',true),
        ('antiai.mark','system.setting',true),
        ('antiai.revoke','system.setting',true)
    ) p(key,previous_key,admin_only)
    WHERE r.builtin IS TRUE
      AND (r.permissions::jsonb ? 'identity.admin'
           OR (NOT p.admin_only AND r.permissions::jsonb ? 'identity.teacher'))
      AND r.permissions::jsonb ? p.previous_key
      AND NOT (r.permissions::jsonb ? p.key)
), additions AS (
    SELECT id, jsonb_agg(key ORDER BY key) AS keys FROM grants GROUP BY id
)
UPDATE role r SET permissions = (r.permissions::jsonb || a.keys)::text
FROM additions a WHERE a.id = r.id;
