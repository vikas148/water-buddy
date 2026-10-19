-- Ads, set on the admin panel's Ads page: one row, every change in the audit log.
-- Until an admin saves it, there are no ads (src/modules/ads/ads-settings.ts DEFAULT_ADS).
CREATE TABLE ads_settings (
  id         int PRIMARY KEY DEFAULT 1 CHECK (id = 1),
  settings   jsonb NOT NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  updated_by uuid REFERENCES admin_users(id) ON DELETE SET NULL
);

-- Droplets for watching a rewarded ad are wallet_txns with reason 'ad_reward'; counted per day.
CREATE INDEX ON wallet_txns (user_id, created_at) WHERE reason = 'ad_reward';
