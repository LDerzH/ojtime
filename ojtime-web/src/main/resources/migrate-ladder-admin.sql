BEGIN;

UPDATE role
SET permissions = (permissions::jsonb || '["ladder.manage"]'::jsonb)::text,
    updated_at = now()
WHERE name = '管理员' AND builtin AND NOT (permissions::jsonb ? 'ladder.manage');

INSERT INTO role (name, description, permissions, sort)
VALUES ('天梯管理员', '查看全站双人对战记录和天梯分，含未定级玩家', '["ladder.manage"]', 60)
ON CONFLICT (name) DO NOTHING;

COMMIT;
