ALTER TABLE contest
    ADD COLUMN IF NOT EXISTS allow_copy_paste boolean NOT NULL DEFAULT true,
    ADD COLUMN IF NOT EXISTS allowed_languages varchar(64),
    ADD COLUMN IF NOT EXISTS show_ranking boolean NOT NULL DEFAULT true;
