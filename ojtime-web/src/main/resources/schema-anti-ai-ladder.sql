-- 防AI作弊 · 命中自动升级阶梯（L1~L4）
-- 幂等：可重复执行

-- 本次违规判定的升级级别（1=基础处罚，2=灰名14天+通知班主任，3=灰名30天+全班通报，4=转人工+取消本场提交）
ALTER TABLE anti_ai_violation ADD COLUMN IF NOT EXISTS escalation_level integer NOT NULL DEFAULT 1;
