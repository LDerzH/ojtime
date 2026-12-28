ALTER TABLE contest
    ADD COLUMN IF NOT EXISTS arena_enabled boolean NOT NULL DEFAULT false;

UPDATE contest
SET arena_enabled = true
WHERE studio_enabled = true
   OR screen_switch_monitor = true
   OR allow_copy_paste = false
   OR (allowed_languages IS NOT NULL AND allowed_languages <> '');
