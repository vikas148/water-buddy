-- Droplet packs: one-time Google Play products that add Droplets to the wallet.
-- One row per purchase token, so verifying the same purchase twice never pays out twice.
-- Kept when an account is deleted, like subscriptions (Play and tax records).
CREATE TABLE product_purchases (
  purchase_token text PRIMARY KEY,
  user_id        uuid NOT NULL,
  product_id     text NOT NULL,
  order_id       text,
  droplets       int NOT NULL,
  price_micros   bigint,
  currency       text,
  consumed       bool NOT NULL DEFAULT false,
  refunded_at    timestamptz,
  created_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON product_purchases (user_id, created_at DESC);
CREATE INDEX ON product_purchases (created_at);
