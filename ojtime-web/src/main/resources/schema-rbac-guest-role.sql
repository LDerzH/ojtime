-- ============================================================
-- OJTime · 统一 RBAC（P3）：新建内置「游客」角色
-- 数据库: PostgreSQL 16
--
-- 游客 = 未登录请求使用的虚拟身份。其权限点由本角色决定，可在后台「角色管理」调整。
-- builtin=true 且代码层保护：不可删除、不可改名（可改权限点）。
--
-- 幂等：ON CONFLICT (name) DO NOTHING，不覆盖已有权限（避免重跑时冲掉站长改动）。
-- ============================================================

INSERT INTO role (name, description, permissions, deny_permissions, builtin, sort)
VALUES (
  '游客',
  '统一 RBAC：未登录访问者的虚拟角色（默认仅浏览类能力；可勾选调整「游客能看到什么」；系统内置，不可删除/改名）',
  '["problem.view","announcement.view","discuss.view","solution.view","ranking.view","contest.view","training.view","shop.view","settings.view","share.view","realname.submit"]',
  '[]',
  true,
  900
)
ON CONFLICT (name) DO NOTHING;
