-- 题解审核机制（2026-10-07）
-- 幂等：可重复执行（IF NOT EXISTS / WHERE 兜底）。
--
-- 背景：学生提交的题解需审核通过才对外显示；教师/管理员身份（identity.teacher/identity.admin）
-- 提交的题解直接通过（免审）。
--
-- status 三态：pending（待审）/ approved（已通过）/ rejected（已驳回）。
-- 注意：列默认 'approved' 只是为了让【存量题解】不重审；新提交在代码里显式 set pending/approved，
-- 不依赖此默认值。

ALTER TABLE solution ADD COLUMN IF NOT EXISTS status        VARCHAR(16) NOT NULL DEFAULT 'approved';
ALTER TABLE solution ADD COLUMN IF NOT EXISTS review_reason VARCHAR(500);
ALTER TABLE solution ADD COLUMN IF NOT EXISTS reviewed_at   TIMESTAMPTZ;
ALTER TABLE solution ADD COLUMN IF NOT EXISTS reviewed_by   BIGINT;

-- 存量题解一律回填为 approved（不重审）
UPDATE solution SET status = 'approved' WHERE status IS NULL;

-- 状态过滤 / 待审计数
CREATE INDEX IF NOT EXISTS idx_solution_status ON solution (status);
