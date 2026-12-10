BEGIN;
ALTER TABLE contest ADD COLUMN IF NOT EXISTS journey_student_id bigint REFERENCES users(id);
CREATE TABLE IF NOT EXISTS journey_assignment (
  contest_id bigint PRIMARY KEY REFERENCES contest(id),
  teacher_id bigint NOT NULL REFERENCES users(id),
  student_id bigint NOT NULL REFERENCES users(id),
  scope text NOT NULL,
  goal text, evidence text, uncertainty text, published_at timestamptz,
  batch_id uuid NOT NULL, UNIQUE(teacher_id,batch_id,student_id)
);
CREATE INDEX IF NOT EXISTS journey_student_idx ON journey_assignment(student_id,contest_id);
CREATE TABLE IF NOT EXISTS journey_stage (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  assignment_id bigint NOT NULL REFERENCES journey_assignment(contest_id),
  seq integer NOT NULL, title text NOT NULL, material text NOT NULL DEFAULT '',
  UNIQUE(assignment_id,seq)
);
CREATE TABLE IF NOT EXISTS journey_item (
  stage_id bigint NOT NULL REFERENCES journey_stage(id),
  seq integer NOT NULL, problem_id bigint NOT NULL REFERENCES problem(id),
  help_seen_at timestamptz, help_reported boolean NOT NULL DEFAULT false,
  PRIMARY KEY(stage_id,problem_id), UNIQUE(stage_id,seq)
);
CREATE INDEX IF NOT EXISTS journey_problem_idx ON journey_item(problem_id,stage_id);
CREATE TABLE IF NOT EXISTS journey_review_view (
  assignment_id bigint NOT NULL REFERENCES journey_assignment(contest_id),
  problem_id bigint NOT NULL REFERENCES problem(id),
  first_seen_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY(assignment_id,problem_id)
);
-- Earliest valid AC per item, in stage order. Later-stage pre-solves do not unlock it.
CREATE OR REPLACE FUNCTION journey_windows(assignment bigint)
RETURNS TABLE(stage_id bigint, opened timestamptz, completed timestamptz)
LANGUAGE sql STABLE AS $$
 WITH RECURSIVE windows(seq,opened) AS (
   SELECT 1,published_at FROM journey_assignment WHERE contest_id=assignment AND published_at IS NOT NULL
   UNION ALL
   SELECT w.seq+1, pass.finished FROM windows w
   JOIN journey_stage s ON s.assignment_id=assignment AND s.seq=w.seq
   CROSS JOIN LATERAL (
      SELECT CASE WHEN count(*)=count(ac.at) THEN max(ac.at) END AS finished
      FROM journey_item i LEFT JOIN LATERAL (
        SELECT min(greatest(r.created_at,r.judged_at)) AS at FROM record r
        JOIN journey_assignment j ON j.student_id=r.user_id AND j.contest_id=assignment
        WHERE r.problem_id=i.problem_id AND r.created_at>=w.opened AND r.status='AC'
      ) ac ON true WHERE i.stage_id=s.id
   ) pass WHERE pass.finished IS NOT NULL
 )
 SELECT s.id,w.opened,n.opened FROM journey_stage s
 LEFT JOIN windows w ON w.seq=s.seq LEFT JOIN windows n ON n.seq=s.seq+1
 WHERE s.assignment_id=assignment
$$;
CREATE OR REPLACE FUNCTION journey_waiting_for_attempt(student bigint)
RETURNS TABLE(problem_id bigint) LANGUAGE sql STABLE AS $$
 SELECT DISTINCT i.problem_id FROM journey_assignment j
 CROSS JOIN LATERAL journey_windows(j.contest_id) w
 JOIN journey_item i ON i.stage_id=w.stage_id
 WHERE j.student_id=student AND w.opened IS NOT NULL AND w.completed IS NULL
 AND NOT EXISTS (SELECT 1 FROM record r WHERE r.user_id=student AND r.problem_id=i.problem_id AND r.created_at>=w.opened)
$$;
COMMIT;
