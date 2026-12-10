-- ============================================================
-- OJTime · 阶段194 「系统账号」与「站点所有者」分离 · 迁移脚本
-- 数据库: PostgreSQL 16
--
-- 背景（站长 2026-10-05 明确）：
--   * LDerzH = 唯一「站点所有者」(owner)：权限恒为全量、不可被降权/删角色；
--   * admin  = 「系统账号」(system)   ：权限仍恒为全量（与 owner 同等，用于发系统类消息），
--              但身份标识是「系统账号」而非「所有者」：is_owner=false、is_system=true。
--
-- 做法：新增 users.is_system 列；LDerzH 保持 is_owner=true；admin 由 owner 移出，改标 system。
--   权限判定（RolePermissionResolver.effectivePermissions）对 owner 或 system 均直接返回全量；
--   受保护判定（不可删角色/不可降权/不可禁用/不可重置密码/不可改名）对 owner 或 system 均生效。
--
-- 幂等：ADD COLUMN IF NOT EXISTS；UPDATE 恒等；可重复执行（第二次执行无副作用）。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -v ON_ERROR_STOP=1 \
--        -f ojfinal2/ojtime-web/src/main/resources/schema-stage194-user-system.sql
--
-- 回滚:
--   ALTER TABLE users DROP COLUMN IF EXISTS is_system;
--   UPDATE users SET is_owner = true WHERE username = 'admin';
--
-- 注意：用户导入/重导脚本必须识别并保持 is_system（见 UserImportImporter / OwnerRegistry）。
-- ============================================================

-- 1) 新增列（幂等）
ALTER TABLE users ADD COLUMN IF NOT EXISTS is_system boolean NOT NULL DEFAULT false;

-- 2) 表属主 + 授权（防止读取权限导致的 500；历史踩坑：contest_excluded_user 缺此步）
ALTER TABLE users OWNER TO ojtime;
GRANT ALL ON users TO ojtime;

-- 3) 按用户名置位（不使用 id，重导后 ID 可能变化）
--    LDerzH = 唯一站点所有者
UPDATE users SET is_system = false, is_owner = true  WHERE username = 'LDerzH';
--    admin  = 系统账号（权限仍全量，但不再是 owner）
UPDATE users SET is_system = true,  is_owner = false WHERE username = 'admin';

-- 4) 兜底：确保站点所有者持有内置「管理员」角色（展示一致性；权限不依赖角色）。
INSERT INTO user_role (user_id, role_id)
SELECT u.id, r.id
FROM users u
JOIN role r ON r.name = '管理员' AND r.builtin = true
WHERE u.is_owner = true
ON CONFLICT (user_id, role_id) DO NOTHING;
