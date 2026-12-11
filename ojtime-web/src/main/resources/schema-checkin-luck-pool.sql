ALTER TABLE checkin_record
    ADD COLUMN IF NOT EXISTS luck_name text,
    ADD COLUMN IF NOT EXISTS luck_color text,
    ADD COLUMN IF NOT EXISTS luck_desc text;

DROP INDEX IF EXISTS uq_checkin_user_luck_perm;
DROP INDEX IF EXISTS uq_checkin_user_luck_once;
