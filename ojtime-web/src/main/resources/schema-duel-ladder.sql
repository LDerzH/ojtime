-- Keep previous contest Elo available to the existing OJ score calculation.
CREATE TABLE IF NOT EXISTS duel_user_rating (LIKE user_rating INCLUDING ALL);
CREATE TABLE IF NOT EXISTS duel_rating_change (LIKE rating_change INCLUDING ALL);
ALTER TABLE duel_user_rating ALTER COLUMN rating SET DEFAULT 1000;
