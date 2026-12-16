BEGIN;
ALTER TABLE contest_award ADD COLUMN score NUMERIC(9,3);
ALTER TABLE contest_award ADD COLUMN certificate_number VARCHAR(80);
ALTER TABLE contest_award ALTER COLUMN division DROP NOT NULL;

UPDATE contest_award
SET certificate_number = btrim(division)
WHERE certificate_number IS NULL AND btrim(division) ~* '^CCF[-－]CSP[-－][A-Z]*[0-9]{4}[-－][0-9]+$';

UPDATE contest_award
SET score = btrim(division)::numeric
WHERE score IS NULL AND btrim(division) ~ '^[0-9]{1,6}([.][0-9]{1,3})?$';

DROP INDEX IF EXISTS idx_contest_award_active;
CREATE UNIQUE INDEX IF NOT EXISTS idx_contest_award_active_score
    ON contest_award(user_id, competition, award_year, score, prize, coalesce(certificate_number, ''))
    WHERE status IN ('pending', 'approved') AND division IS NULL;

-- Legacy entries may have multiple historical submissions for the same award.
-- Preserve each application and its evidence when reopening the review queue.
UPDATE contest_award
SET status = 'pending', displayed = FALSE, review_reason = NULL, reviewer_id = NULL, reviewed_at = NULL
WHERE status <> 'pending';
COMMIT;
