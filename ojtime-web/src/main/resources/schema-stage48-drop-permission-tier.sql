-- ============================================================
-- OJTime · 阶段48 「彻底移除 permission 档位」· 数据迁移脚本
-- 数据库: PostgreSQL 16
--
-- 背景：站长要求 users.permission 档位（0=学生 / 10=教师 / 100=管理员）彻底不用，
--   权限完全由「角色 + 权限点」决定：
--     * 代码侧：effectivePermissions 不再回退档位映射（无角色 = 空权限集）；
--       JWT 不再携带 permission claim；isStaff 等改为权限点判定。
--     * 本脚本：把存量用户按其 permission 档位补挂对应的内置角色，
--       使「改造前有权限的用户」改造后权限不变（不放大、不缩小）。
--
-- 为什么需要本脚本：
--   改造前「无任何角色」的用户靠档位映射兜底（例如 0 档自动得到学生 4 点）。
--   废除兜底后，若用户没有角色记录，将失去全部权限（含发帖/题解/私信/AI）。
--   因此必须为所有缺角色的存量用户补挂内置角色；本脚本按档位补齐，
--   等价恢复其改造前的能力。
--
-- users.permission 列：站长同意 <b>保留列、代码不再使用</b>，本脚本不删除该列。
--
-- 幂等：user_role 主键 (user_id, role_id) + ON CONFLICT DO NOTHING；可重复执行。
--       仅当内置角色（学生/教师/管理员，builtin=true）存在时才补挂（stage31 未执行则本脚本为空操作）。
--
-- 执行方式（VPS 项目根目录 /home/ubuntu/ojtime，部署本次改动后执行一次）:
--   set -a; source db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage48-drop-permission-tier.sql
--
-- 回滚：无需（仅新增 user_role 关联；老代码按档位兜底仍可用）。如需撤销：
--   DELETE FROM user_role ur USING role r
--   WHERE ur.role_id = r.id AND r.builtin = true AND r.name IN ('学生','教师','管理员')
--     AND ur.user_id IN (SELECT id FROM users);  -- 谨慎：会清掉所有内置角色关联
-- ============================================================

BEGIN;

-- 1) 按 users.permission 档位补挂内置角色：
--    0~9   → 学生
--    10~99 → 教师
--    >=100 → 管理员
--    （与 stage31 第 4 步同口径；此处重跑以覆盖 stage31 之后新产生且无角色的用户。）
INSERT INTO user_role (user_id, role_id)
SELECT u.id, r.id
FROM users u
JOIN role r
  ON r.name = CASE
                WHEN COALESCE(u.permission, 0) >= 100 THEN '管理员'
                WHEN COALESCE(u.permission, 0) >= 10  THEN '教师'
                ELSE '学生'
              END
 AND r.builtin = true
ON CONFLICT (user_id, role_id) DO NOTHING;

-- 2) 站点所有者（is_owner=true）：确保挂上内置「管理员」角色
--    （其权限本就不依赖角色 — is_owner 直接给全量 — 此步仅为数据一致 / 展示）。
INSERT INTO user_role (user_id, role_id)
SELECT u.id, r.id
FROM users u
JOIN role r ON r.name = '管理员' AND r.builtin = true
WHERE u.is_owner = true
ON CONFLICT (user_id, role_id) DO NOTHING;

-- 3) 兜底：仍无任何角色的用户（例如 permission 档位异常）统一挂内置「学生」角色，
--    避免其在废除档位回退后彻底失去发帖等基础能力。
INSERT INTO user_role (user_id, role_id)
SELECT u.id, r.id
FROM users u
JOIN role r ON r.name = '学生' AND r.builtin = true
WHERE NOT EXISTS (SELECT 1 FROM user_role ur WHERE ur.user_id = u.id)
ON CONFLICT (user_id, role_id) DO NOTHING;

COMMIT;

-- 4) 校验（可选，人工核对）：各内置角色绑定用户数
--   SELECT r.name, count(ur.user_id)
--   FROM role r LEFT JOIN user_role ur ON ur.role_id = r.id
--   WHERE r.builtin = true
--   GROUP BY r.name
--   ORDER BY r.name;
