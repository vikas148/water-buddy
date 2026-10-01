-- Direct messages: notifications support sends to people they picked (from the user list or a user's
-- page). Stored as campaigns of kind 'direct'; their sends are recorded with source 'message', so they
-- don't count towards the weekly limit on marketing campaigns.
ALTER TABLE campaigns ADD COLUMN kind text NOT NULL DEFAULT 'campaign' CHECK (kind IN ('campaign', 'direct'));
CREATE INDEX ON campaigns (kind, created_at DESC);
CREATE INDEX ON notification_sends (template_or_campaign_id) WHERE source = 'message';

-- Filtering the user list by country (last_seen_at and created_at have indexes since 0004).
CREATE INDEX ON users (upper(country));
