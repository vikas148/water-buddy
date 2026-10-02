-- Waitlist perks and phones.
-- The phone people use: Android launches first, iPhone later (we email iPhone people when it's out).
ALTER TABLE waitlist ADD COLUMN platform text CHECK (platform IN ('android', 'iphone'));
-- Joining before launch earns a free month of Premium, claimed once: the first time an app account
-- with the same email opens the app. claimed_at stays even if that account is later deleted, so
-- the month can't be claimed twice.
ALTER TABLE waitlist ADD COLUMN claimed_by uuid REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE waitlist ADD COLUMN claimed_at timestamptz;
-- Where promo Premium came from: 'admin' (granted in the panel) or 'waitlist' (the free month).
ALTER TABLE promo_entitlements ADD COLUMN source text NOT NULL DEFAULT 'admin';
