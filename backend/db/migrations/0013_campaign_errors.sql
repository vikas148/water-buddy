-- Why the last batch of a campaign couldn't be sent (for example Firebase Cloud Messaging refused
-- the server's credentials), shown in the admin panel. Cleared when a batch goes through; the
-- scheduled runs keep retrying meanwhile.
ALTER TABLE campaigns ADD COLUMN last_error text;
