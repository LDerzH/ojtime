-- ============================================================
-- 阶段165：题单可见范围三档（training.visibility）
--
-- 原有两档：is_public=true（全体可见）/ is_public=false + clazz_id（下发班级）。
-- 新增第三档：private（仅创建者本人可见，不绑班级）。
--
-- 语义（唯一、可回滚）：
--   public  → is_public = true,  clazz_id = null
--   clazz   → is_public = false, clazz_id = 某班级
--   private → is_public = false, clazz_id = null
-- is_public / clazz_id 与 visibility 保持同步，仅为兼容历史查询保留。
--
-- 幂等：ADD COLUMN IF NOT EXISTS + 幂等 UPDATE，可重复执行。
-- 回滚：ALTER TABLE training DROP COLUMN visibility;（代码回退到旧 jar 即可）
-- ============================================================

ALTER TABLE training ADD COLUMN IF NOT EXISTS visibility varchar(16);

-- 存量回填：is_public=true → public；is_public=false 且有班 → clazz；其余 → private（兜底）。
UPDATE training
   SET visibility = CASE
                      WHEN is_public THEN 'public'
                      WHEN clazz_id IS NOT NULL THEN 'clazz'
                      ELSE 'private'
                    END
 WHERE visibility IS NULL;

ALTER TABLE training ALTER COLUMN visibility SET DEFAULT 'private';

CREATE INDEX IF NOT EXISTS idx_training_visibility
    ON training(visibility) WHERE deleted = false;
