-- AI作弊管理功能：撤销处罚 / 手动标记 / 解除标记
-- 幂等：可重复执行

-- 撤销相关字段
ALTER TABLE anti_ai_violation ADD COLUMN IF NOT EXISTS revoked boolean default false;
ALTER TABLE anti_ai_violation ADD COLUMN IF NOT EXISTS revoked_at timestamptz;
ALTER TABLE anti_ai_violation ADD COLUMN IF NOT EXISTS revoked_by bigint;
ALTER TABLE anti_ai_violation ADD COLUMN IF NOT EXISTS revoke_reason varchar(500);

-- 来源：auto（自动检测）/ manual（手动标记）
ALTER TABLE anti_ai_violation ADD COLUMN IF NOT EXISTS source varchar(20) default 'auto';

-- 处罚前的原始角色 ID 列表（JSON 数组文本），撤销时用于恢复角色
ALTER TABLE anti_ai_violation ADD COLUMN IF NOT EXISTS original_role_ids text;

-- 手动标记时的原因
ALTER TABLE anti_ai_violation ADD COLUMN IF NOT EXISTS manual_reason varchar(500);

-- 索引
CREATE INDEX IF NOT EXISTS idx_anti_ai_violation_revoked ON anti_ai_violation(revoked);
CREATE INDEX IF NOT EXISTS idx_anti_ai_violation_source ON anti_ai_violation(source);
