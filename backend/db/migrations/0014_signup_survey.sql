-- Sign-up with Google and the onboarding survey.

-- The Google account's email (from the verified sign-in token; null for guests). For support and
-- account recovery; masked in the admin panel until revealed with a reason.
ALTER TABLE users ADD COLUMN email text;
CREATE INDEX ON users (lower(email));

-- Survey answers that work out the daily goal. All optional. (Pregnancy stays on the phone.)
ALTER TABLE users ADD COLUMN sex text CHECK (sex IN ('FEMALE', 'MALE', 'OTHER'));
ALTER TABLE users ADD COLUMN birth_year int CHECK (birth_year BETWEEN 1900 AND 2100);
ALTER TABLE users ADD COLUMN height_cm numeric CHECK (height_cm BETWEEN 80 AND 250);
ALTER TABLE users ADD COLUMN exercise_min_week int CHECK (exercise_min_week BETWEEN 0 AND 3000);
ALTER TABLE users ADD COLUMN climate text CHECK (climate IN ('COOL', 'TEMPERATE', 'HOT', 'VERY_HOT'));

-- The buddy picked during sign-up, free; one pick per account.
ALTER TABLE users ADD COLUMN starter_pet text;
ALTER TABLE pets ADD COLUMN starter bool NOT NULL DEFAULT false;
UPDATE pets SET starter = true WHERE slug IN ('olli', 'froggy', 'bunny', 'kitten', 'duckling');
