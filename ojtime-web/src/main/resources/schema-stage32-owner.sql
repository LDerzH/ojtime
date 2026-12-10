-- ============================================================
-- OJTime · 阶段32 站点所有者（Owner）保护 · 迁移脚本
-- 数据库: PostgreSQL 16
--
-- 背景：站长明确 ——
--   * LDerzH（用户名 LDerzH）为「站点所有者」，权限恒为全量；
--   * admin（用户名 admin）与所有者同等权限（发系统类消息用），亦恒全量；
--   * 二者不受角色影响、不可被降权、不可被删角色（即使被配了空角色仍全量）；
--   * fcm 只是普通教师，不做特殊处理。
--
-- 做法：新增 users.is_owner 列，按 username 置位（不写死 id，重导后 ID 可能变化）。
--   权限判定（RoleService.effectivePermissions）对 is_owner=true 直接返回管理员全集，
--   不查角色、不受角色影响；角色管理接口对 owner 用户拒绝写操作。
--
-- 幂等：ADD COLUMN IF NOT EXISTS；UPDATE 恒等；user_role 用 ON CONFLICT DO NOTHING。
--       可重复执行（第二次执行无副作用）。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage32-owner.sql
--
-- 回滚:
--   ALTER TABLE users DROP COLUMN IF EXISTS is_owner;
--   （仅回滚新增列；角色与 user_role 数据不受影响）
--
-- 注意：用户导入/重导脚本（migration/import.py）必须按 username 保持 is_owner，
--       见脚本内 OWNER_USERNAMES 常量。Java 侧可复用
--       com.ojtime.web.auth.perm.OwnerRegistry.isOwnerUsername(String)。
-- ============================================================

-- 1) 新增列（幂等）
ALTER TABLE users ADD COLUMN IF NOT EXISTS is_owner boolean NOT NULL DEFAULT false;

-- 2) 按用户名置位（不使用 id，重导后 ID 可能变化）
UPDATE users SET is_owner = true WHERE username IN ('LDerzH', 'admin');

-- 3) 兜底：确保所有者持有内置「管理员」角色（若 stage31 的内置角色存在）。
--    所有者权限本就不依赖角色（is_owner 直接全量），此步只为让「角色列表用户数」一致、
--    并在角色数据缺失时也有合理展示。幂等：ON CONFLICT DO NOTHING。
INSERT INTO user_role (user_id, role_id)
SELECT u.id, r.id
FROM users u
JOIN role r ON r.name = '管理员' AND r.builtin = true
WHERE u.is_owner = true
ON CONFLICT (user_id, role_id) DO NOTHING;
