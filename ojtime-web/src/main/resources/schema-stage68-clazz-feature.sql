-- ============================================================
-- 阶段68：班级功能开关（clazz_feature）
--
-- 键值式：每个班级对某个前端功能（当前仅 shop）单独开关。
-- 缺省语义：某班「没有对应行」= 该功能对该班开放（默认开启）。
-- 因此本表只存「显式配置」，无需为每个班预置行。
-- 学生可用功能 = 其所在各班的并集（任一班开启即可用）；无班级 → 默认开启。
-- 教师/管理员不受此开关限制。
--
-- 幂等：可重复执行。
-- ============================================================

CREATE TABLE IF NOT EXISTS clazz_feature (
    clazz_id   bigint      NOT NULL REFERENCES clazz(id) ON DELETE CASCADE,
    feature    varchar(32) NOT NULL,
    enabled    boolean     NOT NULL DEFAULT true,
    updated_at timestamp with time zone NOT NULL DEFAULT now(),
    PRIMARY KEY (clazz_id, feature)
);

CREATE INDEX IF NOT EXISTS idx_clazz_feature_feature ON clazz_feature (feature);
