ALTER TABLE student_community_grant
    ADD COLUMN IF NOT EXISTS problem_data boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS record_rejudge boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS discuss_review boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS content_review boolean NOT NULL DEFAULT false;
