-- =====================================================================
-- P2 第二块（P2b）迁移：掌握度快照 + 测试点标签
--   幂等：可重复执行。无破坏性操作（仅 CREATE IF NOT EXISTS + 设置默认值）。
--   回滚：见文件末尾注释。
-- =====================================================================

-- 1) 掌握度快照（每日跑批写入；查某学生某知识点 = 取最新 snapshot_date）
CREATE TABLE IF NOT EXISTS mastery_snapshot (
  id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  student_id    BIGINT NOT NULL REFERENCES users(id),
  tag_id        BIGINT NOT NULL REFERENCES knowledge_tag(id),
  score         INTEGER NOT NULL DEFAULT 0,          -- 0-100
  confidence    VARCHAR(16) NOT NULL DEFAULT 'LOW',  -- LOW / MEDIUM / HIGH（由样本数决定）
  sample_count  INTEGER NOT NULL DEFAULT 0,          -- 参与计算的题目数
  snapshot_date DATE NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_mastery_snapshot
  ON mastery_snapshot(student_id, tag_id, snapshot_date);
CREATE INDEX IF NOT EXISTS idx_mastery_snapshot_student
  ON mastery_snapshot(student_id, snapshot_date DESC);
CREATE INDEX IF NOT EXISTS idx_mastery_snapshot_tag
  ON mastery_snapshot(tag_id, snapshot_date DESC);

-- 2) 测试点含义标签（把「多人挂在同一个测试点」翻译成错因）
CREATE TABLE IF NOT EXISTS testcase_label (
  id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  problem_id     BIGINT NOT NULL REFERENCES problem(id),
  testcase_index INTEGER NOT NULL,
  label          VARCHAR(32) NOT NULL,   -- BOUNDARY_ZERO / LARGE_DATA / ...
  note           VARCHAR(255),
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_testcase_label
  ON testcase_label(problem_id, testcase_index);
CREATE INDEX IF NOT EXISTS idx_testcase_label_problem
  ON testcase_label(problem_id);

-- 3) 配置默认值（幂等；管理员可在「系统设置」调整）
INSERT INTO system_setting(key, value) VALUES
  ('plan.mastery.enabled',        'true'),
  ('plan.mastery.halfLifeDays',   '30'),
  ('plan.mastery.lookbackDays',   '180'),
  ('plan.mastery.minSamples',     '3'),
  ('plan.mastery.coeffs',
   '{"FIRST_AC":1.0,"AC_NO_HINT":0.8,"HINT1":0.6,"HINT2":0.4,"SOLUTION":0.2,"FAIL":0.0}'),
  ('plan.mastery.difficultyWeight',
   '{"base":5.5,"slope":0.08,"min":0.6,"max":1.4}'),
  ('plan.mastery.confidence',
   '{"lowMax":2,"mediumMax":7}')
ON CONFLICT (key) DO NOTHING;

-- =====================================================================
-- 回滚（手工执行）：
--   DROP TABLE IF EXISTS testcase_label;
--   DROP TABLE IF EXISTS mastery_snapshot;
--   DELETE FROM system_setting WHERE key LIKE 'plan.mastery.%';
-- =====================================================================
