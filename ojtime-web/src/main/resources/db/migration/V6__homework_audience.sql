ALTER TABLE contest ADD COLUMN homework_audience varchar(16);

-- Existing assignments retain their original audience rules.
ALTER TABLE contest ADD CONSTRAINT contest_homework_audience_check CHECK (
    homework_audience IS NULL OR (
        homework_audience IN ('class', 'students')
        AND kind = 'homework'
        AND is_public IS FALSE
        AND allow_register IS FALSE
    )
);
