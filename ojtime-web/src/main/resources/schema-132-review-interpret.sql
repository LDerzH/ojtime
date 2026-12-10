-- ============================================================
-- OJTime · 132「课前讲评要点接入 AI 解读」· 迁移脚本
-- 数据库: PostgreSQL 16   字符集 UTF8
-- 说明:
--   讲评要点（GET /api/plan/review-points）在规则「事实」之上，增加 AI「翻译」：
--   为每个讲评点补 insight（可能原因）+ advice（怎么讲）。
--   本脚本只登记新的可配置项（开关 / 上限 / 超时 / prompt 模板 / 降级文案），
--   代码里另有兜底默认值（SettingDefaults / AiTaskSettings），不依赖本脚本也能跑。
-- 幂等: INSERT ... ON CONFLICT (key) DO NOTHING，可重复执行。
-- 执行方式（VPS 项目根目录）:
--   set -a; source /home/ubuntu/ojtime/db.env; set +a; export PGPASSWORD="$OJTIME_DB_PASSWORD"
--   psql -h 127.0.0.1 -U ojtime -d ojtime -f ojtime-web/src/main/resources/schema-132-review-interpret.sql
-- 回滚:
--   DELETE FROM system_setting WHERE key LIKE 'plan.ai.reviewInterpret.%'
--     OR key IN ('plan.ai.prompt.REVIEW_INTERPRET.system',
--                'plan.ai.prompt.REVIEW_INTERPRET.user',
--                'plan.ai.fallback.REVIEW_INTERPRET');
-- ============================================================

INSERT INTO system_setting(key, value) VALUES
  ('plan.ai.reviewInterpret.enabled', 'true'),
  ('plan.ai.reviewInterpret.maxCodes', '5'),
  ('plan.ai.reviewInterpret.timeoutMs', '15000'),
  ('plan.ai.prompt.REVIEW_INTERPRET.system',
   '你是信息学奥赛教练助手。下面给出的是系统规则统计出的班级「课前讲评要点」（事实数据：谁通过率低、最多人挂在哪个测试点、主要错误类型）。请你在不修改、不新增任何数字/题目/学生的前提下，为每个讲评点补两段话：1) insight：可能的原因（结合错误码、失败测试点、边界与常见坑做合理推断，措辞用「可能/大概」）；2) advice：给教练的具体讲评建议（怎么讲、讲什么、让学生做什么）。硬性要求：只输出一个 JSON 数组，元素形如 {"rank":1,"insight":"...","advice":"..."}，rank 必须与给定讲评点一致；不得给出完整题解或可直接提交的代码；用中文、简洁分点；不要输出多余文字。'),
  ('plan.ai.prompt.REVIEW_INTERPRET.user',
   E'训练实例：{{instanceId}}，课次：{{lessonIndex}}（已匿名，无姓名/学号）。\n\n规则算出的讲评点（JSON，事实数据，禁止改动）：\n{{facts}}\n\n可选：该题最近未通过提交的代码样本（已匿名，最多 {{maxCodes}} 份，实际 {{sampleCount}} 份）：\n{{samples}}\n\n请输出每个讲评点的 insight/advice（JSON 数组）。'),
  ('plan.ai.fallback.REVIEW_INTERPRET',
   '（AI 暂不可用）讲评要点仅提供规则统计与通用建议，未做错因解读，请老师结合课堂判断。')
ON CONFLICT (key) DO NOTHING;
