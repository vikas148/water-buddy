-- Water Buddy initial schema. Everything is keyed by user_id so it can be sharded later.

CREATE TABLE users (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  firebase_uid  text UNIQUE NOT NULL,
  name          text,
  country       text,
  city          text,
  tz            text NOT NULL DEFAULT 'Asia/Kolkata',
  status        text NOT NULL DEFAULT 'active', -- active | suspended | deleted
  goal_ml       int,
  wake_time     time,
  sleep_time    time,
  weight_kg     numeric,
  activity      text,
  overlay_mode  text NOT NULL DEFAULT 'off',
  created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE devices (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id      uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  fcm_token    text UNIQUE NOT NULL,
  app_version  text,
  os_version   text,
  last_seen_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON devices (user_id);

-- id is the client UUID, so batch retries upsert instead of duplicating.
CREATE TABLE drink_logs (
  id         uuid NOT NULL,
  user_id    uuid NOT NULL,
  amount_ml  int NOT NULL CHECK (amount_ml > 0 AND amount_ml <= 5000),
  logged_at  timestamptz NOT NULL,
  source     text NOT NULL DEFAULT 'app',
  PRIMARY KEY (id, logged_at)
) PARTITION BY RANGE (logged_at);
CREATE INDEX ON drink_logs (user_id, logged_at);
-- TODO: create monthly partitions ahead of time (pg_partman or a scheduled job).
CREATE TABLE drink_logs_default PARTITION OF drink_logs DEFAULT;

CREATE TABLE daily_totals (
  user_id  uuid NOT NULL,
  day      date NOT NULL,
  total_ml int NOT NULL DEFAULT 0,
  goal_ml  int NOT NULL,
  met      bool NOT NULL DEFAULT false,
  PRIMARY KEY (user_id, day)
);

CREATE TABLE streaks (
  user_id      uuid PRIMARY KEY,
  current      int NOT NULL DEFAULT 0,
  best         int NOT NULL DEFAULT 0,
  last_met_day date
);

CREATE TABLE wallets (
  user_id  uuid PRIMARY KEY,
  droplets int NOT NULL DEFAULT 0 CHECK (droplets >= 0)
);

CREATE TABLE wallet_txns (
  id         bigserial PRIMARY KEY,
  user_id    uuid NOT NULL,
  delta      int NOT NULL,
  reason     text NOT NULL,
  ref        text,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON wallet_txns (user_id, created_at);

CREATE TABLE pets (
  id             serial PRIMARY KEY,
  slug           text UNIQUE NOT NULL,
  name           text NOT NULL,
  rarity         text NOT NULL DEFAULT 'common',
  price_droplets int NOT NULL DEFAULT 0,
  premium_only   bool NOT NULL DEFAULT false,
  rive_url       text,
  active         bool NOT NULL DEFAULT true
);

CREATE TABLE user_pets (
  user_id     uuid NOT NULL,
  pet_id      int NOT NULL REFERENCES pets(id),
  stage       int NOT NULL DEFAULT 0,
  acquired_at timestamptz NOT NULL DEFAULT now(),
  is_active   bool NOT NULL DEFAULT false,
  PRIMARY KEY (user_id, pet_id)
);

-- Stored once per pair with user_a < user_b.
CREATE TABLE friendships (
  user_a     uuid NOT NULL,
  user_b     uuid NOT NULL,
  status     text NOT NULL DEFAULT 'pending',
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_a, user_b),
  CHECK (user_a < user_b)
);
CREATE INDEX ON friendships (user_b);

CREATE TABLE nudges (
  id         bigserial PRIMARY KEY,
  from_user  uuid NOT NULL,
  to_user    uuid NOT NULL,
  message_id int,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON nudges (to_user, created_at);

CREATE TABLE subscriptions (
  id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id        uuid NOT NULL,
  product_id     text NOT NULL,
  purchase_token text UNIQUE NOT NULL,
  state          text NOT NULL, -- active | grace | on_hold | paused | canceled | expired
  expires_at     timestamptz,
  auto_renew     bool,
  updated_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON subscriptions (user_id);

CREATE TABLE billing_events (
  id             bigserial PRIMARY KEY,
  user_id        uuid,
  purchase_token text,
  event_type     text NOT NULL,
  payload        jsonb NOT NULL,
  received_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON billing_events (user_id, received_at);

-- Promo entitlements granted from admin (never fake purchases).
CREATE TABLE promo_entitlements (
  id         bigserial PRIMARY KEY,
  user_id    uuid NOT NULL,
  expires_at timestamptz NOT NULL,
  reason     text NOT NULL,
  granted_by uuid,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE feature_flags (
  key         text PRIMARY KEY,
  enabled     bool NOT NULL DEFAULT false,
  rollout_pct int NOT NULL DEFAULT 0 CHECK (rollout_pct BETWEEN 0 AND 100),
  rules       jsonb NOT NULL DEFAULT '{}',
  updated_by  uuid,
  updated_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE message_packs (
  id      serial PRIMARY KEY,
  species text NOT NULL,
  mood    text NOT NULL,
  locale  text NOT NULL DEFAULT 'en',
  text    text NOT NULL,
  weight  int NOT NULL DEFAULT 1,
  active  bool NOT NULL DEFAULT true
);

CREATE TABLE campaigns (
  id         bigserial PRIMARY KEY,
  title      text NOT NULL,
  body       text NOT NULL,
  deep_link  text,
  audience   jsonb NOT NULL,
  schedule   jsonb,
  status     text NOT NULL DEFAULT 'draft',
  created_by uuid,
  stats      jsonb NOT NULL DEFAULT '{}'
);

CREATE TABLE notification_templates (
  id      serial PRIMARY KEY,
  type    text NOT NULL,
  species text,
  mood    text,
  locale  text NOT NULL DEFAULT 'en',
  text    text NOT NULL,
  active  bool NOT NULL DEFAULT true
);

CREATE TABLE notification_sends (
  user_id                  uuid NOT NULL,
  source                   text NOT NULL, -- nudge | social | campaign
  template_or_campaign_id  bigint,
  sent_at                  timestamptz NOT NULL DEFAULT now(),
  opened_at                timestamptz
);
CREATE INDEX ON notification_sends (user_id, sent_at);

CREATE TABLE admin_users (
  id    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  email text UNIQUE NOT NULL,
  role  text NOT NULL -- owner | admin | support | content | analyst
);

CREATE TABLE audit_log (
  id       bigserial PRIMARY KEY,
  admin_id uuid NOT NULL,
  action   text NOT NULL,
  target   text,
  reason   text,
  before   jsonb,
  after    jsonb,
  at       timestamptz NOT NULL DEFAULT now()
);
