-- Artwork managed from the admin panel. Every upload is kept as a version; one version per
-- slot is live. The app downloads the live set (GET /v1/art/manifest).

CREATE TABLE art_versions (
  id            bigserial PRIMARY KEY,
  slot          text NOT NULL,
  storage_key   text UNIQUE NOT NULL,
  sha256        text NOT NULL,
  content_type  text NOT NULL,
  size_bytes    int NOT NULL,
  width         int,
  height        int,
  original_name text,
  uploaded_by   uuid REFERENCES admin_users(id),
  created_at    timestamptz NOT NULL DEFAULT now(),
  UNIQUE (slot, sha256)
);
CREATE INDEX ON art_versions (slot, created_at DESC);

CREATE TABLE art_live (
  slot         text PRIMARY KEY,
  version_id   bigint NOT NULL REFERENCES art_versions(id),
  published_by uuid REFERENCES admin_users(id),
  published_at timestamptz NOT NULL DEFAULT now()
);
