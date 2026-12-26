ALTER TABLE contest
    ADD COLUMN IF NOT EXISTS studio_enabled boolean NOT NULL DEFAULT false;
