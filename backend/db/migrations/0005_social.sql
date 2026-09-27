-- v1.1 social: friends and nudges, Droplets, the buddy collection, reports.

-- Friend code (shared to add friends), the buddy living in the pond, and push language.
ALTER TABLE users ADD COLUMN friend_code text UNIQUE;
ALTER TABLE users ADD COLUMN active_pet text NOT NULL DEFAULT 'olli';

-- Friendships are stored once per pair (user_a < user_b). A block keeps the row so the
-- blocked person can't add the other again.
ALTER TABLE friendships ADD COLUMN blocked_by uuid;
UPDATE friendships SET status = 'accepted' WHERE status = 'pending';

CREATE INDEX IF NOT EXISTS nudges_from_to_idx ON nudges (from_user, to_user, created_at);

CREATE TABLE reports (
  id          bigserial PRIMARY KEY,
  reporter    uuid NOT NULL,
  reported    uuid NOT NULL,
  reason      text NOT NULL,          -- name | nudges | other
  details     text,
  status      text NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'resolved', 'dismissed')),
  resolved_by uuid REFERENCES admin_users(id),
  resolved_at timestamptz,
  note        text,
  created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON reports (status, created_at DESC);
CREATE INDEX ON reports (reported);

-- The buddy catalog. Olli is everyone's first buddy and costs nothing.
ALTER TABLE pets ADD COLUMN description text NOT NULL DEFAULT '';
ALTER TABLE pets ADD COLUMN sort int NOT NULL DEFAULT 0;
-- Grows up once the owner's best streak reaches this many days (tadpole to frog, duckling to duck).
ALTER TABLE pets ADD COLUMN evolves_at_streak int;
ALTER TABLE pets ADD COLUMN young_name text;

INSERT INTO pets (slug, name, rarity, price_droplets, description, sort, evolves_at_streak, young_name) VALUES
  ('olli', 'Olli', 'common', 0, 'A baby otter with a blue fish plush. Your first buddy.', 0, NULL, NULL),
  ('froggy', 'Froggy', 'common', 150, 'Starts as a tadpole and grows into a frog after a 7-day streak.', 1, 7, 'Tadpole'),
  ('bunny', 'Bunny', 'common', 200, 'Floppy ears, hops at every glass.', 2, NULL, NULL),
  ('kitten', 'Kitten', 'common', 250, 'Loves water (surprisingly).', 3, NULL, NULL),
  ('duckling', 'Ducky', 'rare', 300, 'Starts as a duckling and grows into a proud duck after a 30-day streak.', 4, 30, 'Duckling'),
  ('axolotl', 'Axolotl', 'rare', 400, 'Always smiling, a little pink.', 5, NULL, NULL),
  ('koi', 'Koi', 'epic', 500, 'A lucky fish for serious drinkers.', 6, NULL, NULL)
ON CONFLICT (slug) DO NOTHING;
