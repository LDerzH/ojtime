BEGIN;
ALTER TABLE report
    ADD COLUMN IF NOT EXISTS resolution_reason varchar(255),
    ADD COLUMN IF NOT EXISTS handled_at timestamptz,
    ADD COLUMN IF NOT EXISTS handled_by bigint;
COMMIT;
