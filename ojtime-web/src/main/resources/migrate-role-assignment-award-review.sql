BEGIN;

INSERT INTO role (name, description, permissions, sort)
VALUES ('奖项审核员', '审核和更正竞赛奖项申请，查看关联证明并接收奖项审核提醒。', '["award.review"]', 19)
ON CONFLICT (name) DO NOTHING;

-- Make 教师plus an extension of the teaching role for existing holders.
INSERT INTO user_role (user_id, role_id)
SELECT ur.user_id, teacher.id
FROM user_role ur JOIN role plus ON plus.id = ur.role_id AND plus.name = '教师plus'
CROSS JOIN role teacher WHERE teacher.name = '教师'
ON CONFLICT DO NOTHING;

UPDATE role SET description = '教师扩展角色，与教师角色搭配使用。可跨作者维护题目、比赛、题单和教学班，另含实名审核、禁言、文件和徽章管理。'
WHERE name = '教师plus';

DELETE FROM user_role ur USING role student, role limited
WHERE student.name = '学生' AND limited.name = '受限学生' AND ur.role_id = student.id
  AND EXISTS (SELECT 1 FROM user_role x WHERE x.user_id = ur.user_id AND x.role_id = limited.id);

UPDATE role SET name = '审核组（已停用）', description = '历史角色，已停用。实名审核请使用实名审核员，奖项审核请使用奖项审核员。',
    permissions = '[]', updated_at = now()
WHERE name = '审核组' AND NOT EXISTS (
    SELECT 1 FROM user_role ur WHERE ur.role_id = role.id
);

COMMIT;
