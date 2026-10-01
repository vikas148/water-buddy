-- Admin insights: a payments ledger for revenue (MRR, ARR), server logs and traffic stats for
-- support, and per-user detailed logging.

-- One row per Google Play order: each subscription charge (first payment and every renewal) and
-- each Droplet pack. Revenue numbers are worked out from it, so each one can be traced to orders
-- in Play Console. Amounts are the prices the app showed; Play's financial reports are what's paid.
-- Kept when an account is deleted, like subscriptions (tax and payment records).
CREATE TABLE payments (
  order_id       text PRIMARY KEY,
  user_id        uuid,
  purchase_token text NOT NULL,
  kind           text NOT NULL CHECK (kind IN ('subscription', 'pack')),
  product_id     text NOT NULL,
  plan           text,
  -- How many months one subscription charge pays for (1 monthly, 12 yearly); null for packs.
  period_months  int,
  amount_micros  bigint,
  currency       text,
  country        text,
  charged_at     timestamptz NOT NULL,
  refunded_at    timestamptz,
  created_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON payments (charged_at);
CREATE INDEX ON payments (user_id, charged_at DESC);
CREATE INDEX ON payments (purchase_token);

-- What was already bought before the ledger existed.
INSERT INTO payments (order_id, user_id, purchase_token, kind, product_id, plan, period_months, amount_micros, currency, country, charged_at)
SELECT s.latest_order_id, s.user_id, s.purchase_token, 'subscription', s.product_id, s.base_plan,
       CASE WHEN COALESCE(s.base_plan, '') ILIKE '%year%' THEN 12 ELSE 1 END,
       s.price_micros, s.currency, u.country,
       LEAST(now(), COALESCE(s.expires_at - make_interval(months => CASE WHEN COALESCE(s.base_plan, '') ILIKE '%year%' THEN 12 ELSE 1 END),
                             s.started_at, s.created_at))
FROM subscriptions s LEFT JOIN users u ON u.id = s.user_id
WHERE s.latest_order_id IS NOT NULL AND NOT s.in_trial AND s.state IN ('active', 'canceled', 'grace', 'expired')
ON CONFLICT (order_id) DO NOTHING;

INSERT INTO payments (order_id, user_id, purchase_token, kind, product_id, amount_micros, currency, country, charged_at, refunded_at)
SELECT COALESCE(p.order_id, p.purchase_token), p.user_id, p.purchase_token, 'pack', p.product_id, p.price_micros, p.currency, u.country,
       p.created_at, p.refunded_at
FROM product_purchases p LEFT JOIN users u ON u.id = p.user_id
ON CONFLICT (order_id) DO NOTHING;

-- Exchange rates for revenue totals in US dollars, entered on the Revenue page: 1 unit = usd_rate USD.
CREATE TABLE fx_rates (
  currency   text PRIMARY KEY,
  usd_rate   numeric NOT NULL CHECK (usd_rate > 0),
  updated_by uuid REFERENCES admin_users(id),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- Server logs: failed API requests, warnings and errors from the server itself, and every request
-- from users with detailed logging switched on. No request bodies. Kept 30 days.
CREATE TABLE server_logs (
  id          bigserial PRIMARY KEY,
  at          timestamptz NOT NULL DEFAULT now(),
  level       text NOT NULL CHECK (level IN ('error', 'warn', 'info')),
  -- 'request', or the part of the server that wrote it (BillingService, ...).
  source      text NOT NULL,
  user_id     uuid,
  method      text,
  route       text,
  path        text,
  status      int,
  ms          int,
  app_version int,
  message     text,
  detail      text
);
CREATE INDEX ON server_logs (at DESC);
CREATE INDEX ON server_logs (user_id, at DESC) WHERE user_id IS NOT NULL;
CREATE INDEX ON server_logs (level, at DESC);

-- Requests per route per hour, for error rates and slow endpoints. Kept 90 days.
CREATE TABLE api_stats (
  hour     timestamptz NOT NULL,
  method   text NOT NULL,
  route    text NOT NULL,
  requests int NOT NULL DEFAULT 0,
  err_4xx  int NOT NULL DEFAULT 0,
  err_5xx  int NOT NULL DEFAULT 0,
  total_ms bigint NOT NULL DEFAULT 0,
  max_ms   int NOT NULL DEFAULT 0,
  -- Slower than a second.
  slow     int NOT NULL DEFAULT 0,
  PRIMARY KEY (hour, method, route)
);

-- Support can record every request from one user for a while (admin panel → user → Detailed logging).
ALTER TABLE users ADD COLUMN debug_until timestamptz;
