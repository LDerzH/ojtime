-- 135 通用文件 / 图床：file_object 表 + users.avatar_file_id
-- 幂等脚本：可重复执行（IF NOT EXISTS 全覆盖）。建议以 `psql -v ON_ERROR_STOP=1 -f` 执行。
-- 新建日期：2026-09-26

-- 1) 文件对象表 -----------------------------------------------------------------
-- 去重键 = sha256(重编码后字节)；唯一索引带 deleted=false 条件（软删后可重传同图）。
-- storage_path 相对 ojtime.storage.root；owner_id 记首次上传者；一期不做引用 GC。
CREATE TABLE IF NOT EXISTS file_object (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_id      BIGINT REFERENCES users(id),
    hash          CHAR(64)     NOT NULL,
    mime          VARCHAR(64)  NOT NULL,
    ext           VARCHAR(16)  NOT NULL,
    size_bytes    BIGINT       NOT NULL,
    width         INTEGER,
    height        INTEGER,
    storage_path  VARCHAR(512) NOT NULL,
    scope         VARCHAR(32)  NOT NULL DEFAULT 'common',
    ref_count     INTEGER      NOT NULL DEFAULT 0,
    deleted       BOOLEAN      NOT NULL DEFAULT false,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- 去重唯一索引（仅未删除行参与）
CREATE UNIQUE INDEX IF NOT EXISTS uq_file_object_hash ON file_object(hash) WHERE deleted = false;

-- 按上传者 + 时间（配额统计 / 管理端列表）
CREATE INDEX IF NOT EXISTS idx_file_object_owner ON file_object(owner_id, created_at DESC);

-- 2) users 加头像列 -------------------------------------------------------------
ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_file_id BIGINT REFERENCES file_object(id);

-- 3) 头像列索引（可选，便于按文件反查；表小，无强制需要） -----------------------
CREATE INDEX IF NOT EXISTS idx_users_avatar_file ON users(avatar_file_id);

-- 4) 角色权限点数据迁移（关键！）--------------------------------------------------
-- 授权实际来自「用户所属角色的权限点并集」（role.permissions，JSON 数组文本），
-- 只改 PermKeys/PermCatalog/RolePermissions 三个 Java 常量并不会让存量角色获得新点。
-- 故必须把新点写入 role 表，否则学生/教师等非 Owner 用户拿不到 file.upload → 上传 403。
--
-- 口径：
--   * file.upload 为「全员可达」点 → 授予所有角色（含自定义角色）。未实名组/待审组
--     同样授予，但其请求仍被实名硬闸门（RealnameGateFilter）拦截，无实际风险。
--   * file.manage 为「管理员专属」点 → 授予已具备 system.setting 的「管理员类」角色。
-- 幂等：`?` 判断已含则不追加；可重复执行。
DO $$
BEGIN
    IF to_regclass('public.role') IS NOT NULL THEN
        -- file.upload → 所有角色
        UPDATE role
        SET permissions = (permissions::jsonb || '["file.upload"]'::jsonb)::text,
            updated_at  = now()
        WHERE NOT (permissions::jsonb ? 'file.upload');

        -- file.manage → 管理员类角色（已含 system.setting）
        UPDATE role
        SET permissions = (permissions::jsonb || '["file.manage"]'::jsonb)::text,
            updated_at  = now()
        WHERE (permissions::jsonb ? 'system.setting')
          AND NOT (permissions::jsonb ? 'file.manage');
    END IF;
END $$;
