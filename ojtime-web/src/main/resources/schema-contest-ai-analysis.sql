-- 比赛榜单 AI 分析表（幂等）
-- 教师对比赛/作业中学生的表现做 AI 分析，缓存结果供后续查看。
CREATE TABLE IF NOT EXISTS contest_ai_analysis (
    id                  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    contest_id          bigint NOT NULL,
    user_id             bigint NOT NULL,
    teacher_id          bigint NOT NULL,
    model               varchar(128),
    overall_score       int,
    overall_comment     text,
    problem_details     text,
    knowledge_summary   text,
    teaching_advice     text,
    tokens_used         int DEFAULT 0,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now()
);

-- 唯一约束：同一老师对同一场比赛的同一学生只存一份最新分析
CREATE UNIQUE INDEX IF NOT EXISTS idx_contest_ai_analysis_unique
    ON contest_ai_analysis(contest_id, user_id, teacher_id);

CREATE INDEX IF NOT EXISTS idx_contest_ai_analysis_contest
    ON contest_ai_analysis(contest_id, teacher_id);
