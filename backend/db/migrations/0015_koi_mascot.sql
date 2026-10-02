-- Koi becomes the main mascot: everyone's free buddy (like Olli, who stays free too), first in the
-- collection and a starter pick, and the buddy new accounts start with. Existing accounts keep theirs.
UPDATE pets SET price_droplets = 0, premium_only = false, rarity = 'common', starter = true, sort = -1, active = true,
       description = 'A lucky little koi who loves splashing around your pond. Your first buddy.'
WHERE slug = 'koi';
UPDATE pets SET description = 'A baby otter with a blue fish plush. Free for everyone.' WHERE slug = 'olli';
ALTER TABLE users ALTER COLUMN active_pet SET DEFAULT 'koi';
