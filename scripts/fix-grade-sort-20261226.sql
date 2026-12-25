-- 修正「河间校区」老年级字典的 sort（2026-12-26）
--
-- 背景：建校时的 6 个年级 sort 重复且方向相反（高二 10 / 高一 10 / 初三 20 / 初二 30 /
-- 初一 40 / 小学 50），而「新的学年」升年级链是按 sort 升序逐档升、最高档毕业：
--   * 重复的 sort=10 → 断档守卫直接阻断（「年级字典存在重复的排序值」）
--   * 即便不阻断，小学 sort=50 是最高档 → 小学会「毕业」，方向完全反了
-- 新校区（校区管理建校）的模板是 小学 10 → 高三 70 递增（= 升一档方向），这里把老数据对齐到同一口径。
--
-- 幂等：按年级名归一，已对齐的行 UPDATE 后值不变；不在名单里的年级（自定义名）不动。
-- 影响：只改 grade.sort 与 updated_at，不动 grade_id 引用、不动用户/班级归属。
-- 备份：执行前已 pg_dump（backups/pre-grade-sort-fix-20261226-040039.sql）。

BEGIN;

UPDATE grade g
SET sort = v.sort, updated_at = now()
FROM (VALUES
    ('小学', 10),
    ('初一', 20),
    ('初二', 30),
    ('初三', 40),
    ('高一', 50),
    ('高二', 60),
    ('高三', 70)
) AS v(name, sort)
WHERE g.name = v.name
  AND g.sort <> v.sort;

-- 校验：每个校区内 sort 不得重复
DO $$
DECLARE dup int;
BEGIN
    SELECT count(*) INTO dup FROM (
        SELECT campus_id, sort FROM grade GROUP BY campus_id, sort HAVING count(*) > 1
    ) t;
    IF dup > 0 THEN
        RAISE EXCEPTION '仍有 % 组重复的 sort（campus_id, sort）', dup;
    END IF;
END $$;

COMMIT;
