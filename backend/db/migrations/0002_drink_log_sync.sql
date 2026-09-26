-- Removals sync as tombstones so the server's totals and streaks match the device.
ALTER TABLE drink_logs ADD COLUMN deleted_at timestamptz;
ALTER TABLE drink_logs ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();
