-- ============================================================
-- OJTime · 阶段20 成就徽章 · 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明: 激励闭环的「成就」部分。
--       badge       徽章定义（key 主键 / name / description / icon / sort）
--       user_badge  用户已获徽章（user_id + badge_key 唯一，防重复授予）
--       种子徽章 7 枚；并对既有数据做一次幂等回填（ON CONFLICT DO NOTHING）
-- 幂等: CREATE TABLE IF NOT EXISTS + INSERT ... ON CONFLICT DO NOTHING，可重复执行。
-- 执行方式（在项目根目录）:
--   source db.env && export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-stage20-badge.sql
-- ============================================================

-- 1. 徽章定义
CREATE TABLE IF NOT EXISTS badge (
    key         VARCHAR(50)  PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    icon        VARCHAR(50),
    sort        INTEGER      NOT NULL DEFAULT 0
);

-- 2. 用户已获徽章（唯一约束防重复授予）
CREATE TABLE IF NOT EXISTS user_badge (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users(id),
    badge_key  VARCHAR(50) NOT NULL REFERENCES badge(key),
    awarded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_user_badge UNIQUE (user_id, badge_key)
);
CREATE INDEX IF NOT EXISTS idx_user_badge_user ON user_badge (user_id);

-- 3. 种子徽章（幂等：已存在则不覆盖）；icon 存 Element Plus 图标名（矢量，跨端一致渲染）
INSERT INTO badge (key, name, description, icon, sort) VALUES
    ('first_ac',      '初露锋芒', '首次通过（AC）一道题',   'Sunrise',   10),
    ('ac_10',         '小有成',   '累计通过 10 道题',        'Star',      20),
    ('ac_50',         '题海行者', '累计通过 50 道题',        'Ship',      30),
    ('ac_100',        '百题斩',   '累计通过 100 道题',       'Trophy',    40),
    ('checkin_7',     '勤学七日', '连续签到 7 天',           'Calendar',  50),
    ('checkin_30',    '月度不辍', '连续签到 30 天',          'AlarmClock',60),
    ('first_contest', '初登赛场', '首次参加比赛',            'Flag',      70)
ON CONFLICT (key) DO NOTHING;

-- 3.1 图标名同步（幂等）：把种子图标名落到已存在的行（兼容早期 emoji 版定义）
UPDATE badge b SET icon = v.icon
FROM (VALUES
    ('first_ac',      'Sunrise'),
    ('ac_10',         'Star'),
    ('ac_50',         'Ship'),
    ('ac_100',        'Trophy'),
    ('checkin_7',     'Calendar'),
    ('checkin_30',    'AlarmClock'),
    ('first_contest', 'Flag')
) AS v(key, icon)
WHERE b.key = v.key AND b.icon IS DISTINCT FROM v.icon;

-- 4. 幂等回填：按既有数据补齐徽章（AC 题数 / 连续签到 / 参赛）
-- 4.1 AC 相关（去重已 AC 且未软删的题目）
WITH ac AS (
    SELECT r.user_id, count(DISTINCT r.problem_id) AS cnt
    FROM record r
    JOIN problem p ON p.id = r.problem_id AND p.deleted = false
    WHERE r.status = 'AC'
    GROUP BY r.user_id
)
INSERT INTO user_badge (user_id, badge_key)
SELECT user_id, 'first_ac' FROM ac WHERE cnt >= 1
ON CONFLICT (user_id, badge_key) DO NOTHING;

WITH ac AS (
    SELECT r.user_id, count(DISTINCT r.problem_id) AS cnt
    FROM record r
    JOIN problem p ON p.id = r.problem_id AND p.deleted = false
    WHERE r.status = 'AC'
    GROUP BY r.user_id
)
INSERT INTO user_badge (user_id, badge_key)
SELECT user_id, 'ac_10' FROM ac WHERE cnt >= 10
ON CONFLICT (user_id, badge_key) DO NOTHING;

WITH ac AS (
    SELECT r.user_id, count(DISTINCT r.problem_id) AS cnt
    FROM record r
    JOIN problem p ON p.id = r.problem_id AND p.deleted = false
    WHERE r.status = 'AC'
    GROUP BY r.user_id
)
INSERT INTO user_badge (user_id, badge_key)
SELECT user_id, 'ac_50' FROM ac WHERE cnt >= 50
ON CONFLICT (user_id, badge_key) DO NOTHING;

WITH ac AS (
    SELECT r.user_id, count(DISTINCT r.problem_id) AS cnt
    FROM record r
    JOIN problem p ON p.id = r.problem_id AND p.deleted = false
    WHERE r.status = 'AC'
    GROUP BY r.user_id
)
INSERT INTO user_badge (user_id, badge_key)
SELECT user_id, 'ac_100' FROM ac WHERE cnt >= 100
ON CONFLICT (user_id, badge_key) DO NOTHING;

-- 4.2 连续签到相关（按历史最大连续天数）
WITH mx AS (
    SELECT user_id, max(continuous_days) AS mx FROM checkin_record GROUP BY user_id
)
INSERT INTO user_badge (user_id, badge_key)
SELECT user_id, 'checkin_7' FROM mx WHERE mx >= 7
ON CONFLICT (user_id, badge_key) DO NOTHING;

WITH mx AS (
    SELECT user_id, max(continuous_days) AS mx FROM checkin_record GROUP BY user_id
)
INSERT INTO user_badge (user_id, badge_key)
SELECT user_id, 'checkin_30' FROM mx WHERE mx >= 30
ON CONFLICT (user_id, badge_key) DO NOTHING;

-- 4.3 参赛相关
INSERT INTO user_badge (user_id, badge_key)
SELECT DISTINCT user_id, 'first_contest' FROM contest_participant
ON CONFLICT (user_id, badge_key) DO NOTHING;
