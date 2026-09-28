-- v1.2: Premium (Play subscriptions), promo grants, A/B experiments.

-- One row per Play purchase token, kept in step with Play (verify, RTDN, nightly check).
ALTER TABLE subscriptions ADD COLUMN base_plan text;
ALTER TABLE subscriptions ADD COLUMN offer text;
ALTER TABLE subscriptions ADD COLUMN in_trial bool NOT NULL DEFAULT false;
ALTER TABLE subscriptions ADD COLUMN acknowledged bool NOT NULL DEFAULT false;
ALTER TABLE subscriptions ADD COLUMN latest_order_id text;
ALTER TABLE subscriptions ADD COLUMN started_at timestamptz;
-- As shown on the paywall when bought (from Play Billing on the phone); for revenue estimates only.
ALTER TABLE subscriptions ADD COLUMN price_micros bigint;
ALTER TABLE subscriptions ADD COLUMN currency text;
ALTER TABLE subscriptions ADD COLUMN created_at timestamptz NOT NULL DEFAULT now();
CREATE INDEX ON subscriptions (state, expires_at);

ALTER TABLE promo_entitlements ADD COLUMN revoked_at timestamptz;
CREATE INDEX ON promo_entitlements (user_id, expires_at);

-- Experiments: each user lands in one variant per experiment (stable hash), recorded the first
-- time the app fetches its config while the experiment runs.
CREATE TABLE experiments (
  key         text PRIMARY KEY,
  description text NOT NULL DEFAULT '',
  -- [{"key": "yearly", "weight": 50}, {"key": "monthly", "weight": 50}]
  variants    jsonb NOT NULL,
  active      bool NOT NULL DEFAULT false,
  started_at  timestamptz,
  ended_at    timestamptz,
  updated_by  uuid REFERENCES admin_users(id),
  updated_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE experiment_assignments (
  experiment_key text NOT NULL REFERENCES experiments(key) ON DELETE CASCADE,
  user_id        uuid NOT NULL,
  variant        text NOT NULL,
  assigned_at    timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (experiment_key, user_id)
);
CREATE INDEX ON experiment_assignments (user_id);

INSERT INTO experiments (key, description, variants) VALUES
  ('paywall_plan', 'Which plan the paywall selects first. Conversion = Premium started after assignment.',
   '[{"key": "yearly", "weight": 50}, {"key": "monthly", "weight": 50}]'),
  ('trial_length', 'Free trial offered on the yearly plan: the app picks the Play offer tagged with the variant.',
   '[{"key": "trial-7d", "weight": 50}, {"key": "trial-14d", "weight": 50}]')
ON CONFLICT (key) DO NOTHING;
