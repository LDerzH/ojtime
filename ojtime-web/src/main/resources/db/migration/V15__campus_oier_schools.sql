ALTER TABLE campus
    ADD COLUMN IF NOT EXISTS oier_schools text NOT NULL DEFAULT '';

UPDATE campus
SET oier_schools = E'河间市英华学校\n河间市英华高级中学\n河间英华学校\n河间市志峥高级中学'
WHERE (name = '河间校区' OR id = 1) AND coalesce(oier_schools, '') = '';
