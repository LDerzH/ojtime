-- ============================================================
-- OJTime · 统一 RBAC（P1/P2）：把浏览/做题/个人等能力纳入角色权限点
-- 数据库: PostgreSQL 16
--
-- 背景：新增了一批「学生侧」权限点（problem.view / problem.submit / …），
-- 原先靠 SecurityConfig 的 permitAll/authenticated 判定，现改由路径→权限点闸门 + 角色决定。
-- 必须把这些点补进各内置/自定义角色，否则会因缺权限点被拦。
--
-- 幂等：用 jsonb 合并 + 去重写回；重复执行无副作用。
-- ============================================================

-- 工具：把一批权限点并入某角色（按 name）
-- 学生侧完整点集（浏览 + 做题 + 社区 + 个人 + 比赛训练）
WITH student_side AS (
  SELECT '["problem.view","announcement.view","discuss.view","solution.view","ranking.view","contest.view","training.view","shop.view","settings.view","share.view","problem.submit","record.view.self","content.report","me.profile","me.files","coin.view","coin.exchange","checkin.use","realname.submit","password.change","contest.participate.student","training.learn","clazz.self"]'::jsonb AS pts
)
UPDATE role SET permissions = (
  SELECT jsonb_agg(DISTINCT v)::text
  FROM jsonb_array_elements_text(role.permissions::jsonb || student_side.pts) AS t(v)
), updated_at = now()
FROM student_side
WHERE role.name IN ('学生','教师','管理员','出题组','题解管理员','比赛管理员');

-- 待审组：游客浏览点 + 做题能力（与 RealnameGateFilter 待审白名单对齐）
WITH pending_side AS (
  SELECT '["problem.view","announcement.view","discuss.view","solution.view","ranking.view","contest.view","training.view","shop.view","settings.view","share.view","problem.submit","record.view.self","realname.submit"]'::jsonb AS pts
)
UPDATE role SET permissions = (
  SELECT jsonb_agg(DISTINCT v)::text
  FROM jsonb_array_elements_text(role.permissions::jsonb || pending_side.pts) AS t(v)
), updated_at = now()
FROM pending_side
WHERE role.name = '待审组';

-- 未实名组：仅能读公开配置 + 提交实名（与 RealnameGateFilter 未实名单一致）
UPDATE role SET permissions = (
  SELECT jsonb_agg(DISTINCT v)::text
  FROM jsonb_array_elements_text(role.permissions::jsonb || '["settings.view","realname.submit"]'::jsonb) AS t(v)
), updated_at = now()
WHERE role.name = '未实名组';
