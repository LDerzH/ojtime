-- 比赛/作业「多班级」支持（阶段：多班/多学生）
-- 新增多对多表 contest_clazz；旧 contest.clazz_id 保留作兼容（读时并入）。
-- 幂等：可重复执行。
CREATE TABLE IF NOT EXISTS contest_clazz (
    contest_id BIGINT NOT NULL REFERENCES contest(id) ON DELETE CASCADE,
    clazz_id   BIGINT NOT NULL REFERENCES clazz(id) ON DELETE CASCADE,
    PRIMARY KEY (contest_id, clazz_id)
);
CREATE INDEX IF NOT EXISTS idx_contest_clazz_clazz ON contest_clazz(clazz_id);

ALTER TABLE contest_clazz OWNER TO ojtime;
GRANT ALL ON contest_clazz TO ojtime;

-- 回填：把现有 contest.clazz_id 并入新表（幂等）
INSERT INTO contest_clazz(contest_id, clazz_id)
SELECT id, clazz_id FROM contest WHERE clazz_id IS NOT NULL
ON CONFLICT DO NOTHING;
