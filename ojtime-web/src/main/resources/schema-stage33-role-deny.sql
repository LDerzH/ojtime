-- ============================================================
-- OJTime · 阶段33 角色「排除权限（deny）」+ 两个权限点 · 迁移脚本
-- 数据库: PostgreSQL 16
--
-- 背景（阶段31 遗留缺陷）：
--   RBAC v1 的权限模型「只增不减」——最终权限 = 所有角色授予权限的并集（纯并集）。
--   于是「禁私信组」（预设，不含 message.send）对同时持有内置「学生」角色的用户无效：
--   并集又把 message.send 带回来了。
--
-- 本次改动：
--   A. role 表新增列 deny_permissions（text，JSON 数组，默认 '[]'）
--      语义：最终权限 = (所有角色授予权限的并集) − (所有角色排除权限的并集)
--      注意：站点所有者（LDerzH / admin，users.is_owner=true）恒为全量，deny 对其无效。
--   B. 新增两个权限点：
--      problem.delete.own —— 删除「自己创建的」题目（不授予全量删除能力）
--      user.view          —— 只读用户名册（名册接口由 user.manage 拆成 user.view / user.manage 两级）
--   C. 内置角色（学生/教师/管理员）的 deny 恒为空；其 permissions 由代码常量同步（含上述新点）。
--   D. 预设「禁私信组」更新为：授予少量基础权限 + 排除 message.send。
--      预设「出题组」补上 problem.delete.own（可删自己的题）。
--
-- 幂等：
--   * ALTER TABLE ADD COLUMN IF NOT EXISTS
--   * 内置角色 ON CONFLICT (name) DO NOTHING（阶段65 起允许管理员自定义内置角色，重跑不得覆盖）
--   * 预设角色用「仅当仍等于旧值时才更新」的条件 UPDATE（不覆盖管理员后续手工修改）
--   * 可重复执行，第二次执行无副作用。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage33-role-deny.sql
--
-- 回滚:
--   ALTER TABLE role DROP COLUMN IF EXISTS deny_permissions;
--   -- 内置角色的 permissions 会保留新增点（problem.delete.own / user.view）；
--   -- 如需完全回退，可重跑 schema-stage31-role.sql 覆盖内置角色权限点，
--   -- 并把预设「出题组」「禁私信组」的手工修改还原（见上方备份）。
--   -- 注意：回滚后「禁私信组」将再次失效（deny 丢失），属预期。
-- ============================================================

-- 1) 新增排除权限列（幂等）
ALTER TABLE role ADD COLUMN IF NOT EXISTS deny_permissions text NOT NULL DEFAULT '[]';

-- 2) 内置角色权限点同步（含阶段33 新点），deny 恒为空
--    学生（不变）
INSERT INTO role (name, description, permissions, deny_permissions, builtin, sort)
VALUES ('学生', '内置角色：所有登录用户的默认能力（发帖/题解/私信/AI）',
        '["discuss.post","solution.post","message.send","ai.use"]', '[]', true, 10)
ON CONFLICT (name) DO NOTHING;

--    教师（新增 problem.delete.own）
INSERT INTO role (name, description, permissions, deny_permissions, builtin, sort)
VALUES ('教师', '内置角色：教师预设包（题目/比赛/训练/班级/公告/审核/看板等）',
        '["problem.create","problem.edit.own","problem.delete","problem.delete.own","problem.data","problem.checker","problem.tag","problem.view.staff","contest.create","contest.edit.own","contest.delete","contest.participant","contest.view.staff","training.create","training.edit.own","training.delete","training.view.staff","clazz.create","clazz.edit.own","clazz.delete","clazz.member","clazz.view.staff","announcement.manage","banner.manage","content.moderate","discuss.post","discuss.moderate","solution.post","solution.moderate","message.send","ai.use","record.view.staff","stats.view","coin.batch","coin.manage"]', '[]', true, 20)
ON CONFLICT (name) DO NOTHING;

--    管理员 = 教师包 ∪ 管理员专属点（新增 problem.delete.own / user.view）
INSERT INTO role (name, description, permissions, deny_permissions, builtin, sort)
VALUES ('管理员', '内置角色：管理员全集（教师包 + 用户/系统/重判/链接/标签/角色等专属点）',
        '["problem.create","problem.edit.own","problem.delete","problem.delete.own","problem.data","problem.checker","problem.tag","problem.view.staff","contest.create","contest.edit.own","contest.delete","contest.participant","contest.view.staff","training.create","training.edit.own","training.delete","training.view.staff","clazz.create","clazz.edit.own","clazz.delete","clazz.member","clazz.view.staff","announcement.manage","banner.manage","content.moderate","discuss.post","discuss.moderate","solution.post","solution.moderate","message.send","ai.use","record.view.staff","stats.view","coin.batch","coin.manage","problem.edit.any","problem.tag.manage","contest.edit.any","training.edit.any","clazz.edit.any","coin.adjust","badge.manage","link.manage","user.view","user.manage","user.group","system.setting","system.audit","judge.rejudge","role.manage"]', '[]', true, 30)
ON CONFLICT (name) DO NOTHING;

-- 3) 预设角色更新（仅当仍等于旧值时才更新，避免覆盖管理员后续手工修改；幂等）

--    出题组：补 problem.delete.own（可删自己创建的题）
UPDATE role
   SET permissions = '["problem.create","problem.edit.own","problem.delete.own","problem.data","problem.checker","problem.tag","problem.view.staff","record.view.staff"]',
       updated_at  = now()
 WHERE name = '出题组'
   AND builtin = false
   AND permissions = '["problem.create","problem.edit.own","problem.data","problem.checker","problem.tag","problem.view.staff","record.view.staff"]';

--    禁私信组：授予少量基础权限 + 排除 message.send（使其对叠加「学生」角色的用户也生效）
UPDATE role
   SET permissions      = '["discuss.post","solution.post","ai.use"]',
       deny_permissions = '["message.send"]',
       description      = '预设：可发帖/题解/AI，但排除 message.send（叠加内置「学生」角色亦可禁私信）',
       updated_at       = now()
 WHERE name = '禁私信组'
   AND builtin = false
   AND permissions = '["discuss.post","solution.post","ai.use"]'
   AND deny_permissions = '[]';
