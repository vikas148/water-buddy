-- Pond decorations: bought with Droplets like buddies, then switched on or off in the pond.
-- They live in the same catalog; user_pets.is_active says whether a decoration is shown.
ALTER TABLE pets ADD COLUMN kind text NOT NULL DEFAULT 'buddy' CHECK (kind IN ('buddy', 'decor'));

INSERT INTO pets (slug, name, kind, rarity, price_droplets, description, sort) VALUES
  ('lotus', 'Lotus flowers', 'decor', 'common', 60, 'Pink lotus flowers floating on the pond.', 100),
  ('lanterns', 'Paper lanterns', 'decor', 'common', 80, 'Warm lanterns strung above the water.', 101),
  ('rubber_duck', 'Rubber duck', 'decor', 'common', 100, 'A tiny yellow duck bobbing along.', 102),
  ('fireflies', 'Fireflies', 'decor', 'rare', 120, 'Little lights that come out at night.', 103),
  ('rainbow', 'Rainbow', 'decor', 'epic', 200, 'A rainbow over the waterfall.', 104)
ON CONFLICT (slug) DO NOTHING;
