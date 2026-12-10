-- ============================================================================
-- OJ 积分双层体系改造：百分位段位 + 对数展示值
-- 阶段：积分双层体系（144 扩展）
-- 本脚本幂等，可重复执行。
-- ============================================================================

-- oj_rating 表新增百分位 + 段位键
ALTER TABLE oj_rating ADD COLUMN IF NOT EXISTS percentile numeric(5,2);
ALTER TABLE oj_rating ADD COLUMN IF NOT EXISTS tier_key varchar(20);

COMMENT ON COLUMN oj_rating.percentile IS '百分位排名（0~100，越小越靠前，0=第1名）';
COMMENT ON COLUMN oj_rating.tier_key IS '段位键（red/orange/yellow/green/cyan/blue/purple/black）';

-- 新增系统配置项（幂等插入）
INSERT INTO system_setting (key, value, updated_at)
VALUES
    ('rating.tier.mode', 'percentile', now()),
    ('rating.tier.percentiles',
     '[{"key":"black","topPercent":3},{"key":"purple","topPercent":10},{"key":"blue","topPercent":25},{"key":"cyan","topPercent":45},{"key":"green","topPercent":65},{"key":"yellow","topPercent":80},{"key":"orange","topPercent":92},{"key":"red","topPercent":100}]',
     now()),
    ('rating.display.logBase', '65', now()),
    ('rating.display.logK', '230', now()),
    ('rating.display.logMax', '9999', now())
ON CONFLICT (key) DO NOTHING;
