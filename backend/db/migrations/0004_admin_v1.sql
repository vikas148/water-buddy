-- Admin v1: feature flags with targeting, editable message packs, staged app config,
-- user support tools. The app reads flags, messages and config from GET /v1/config.

-- Flags are evaluated per user: enabled (kill switch), then rules, then rollout %.
ALTER TABLE feature_flags ADD COLUMN description text NOT NULL DEFAULT '';
ALTER TABLE feature_flags ADD COLUMN created_at timestamptz NOT NULL DEFAULT now();

-- Which surface a line is for: reminder notification, speech bubble of the peeking pet,
-- or their sassier versions after snoozes (mood 'ANY').
ALTER TABLE message_packs ADD COLUMN kind text NOT NULL DEFAULT 'reminder'
  CHECK (kind IN ('reminder', 'sassy', 'bubble', 'sassy_bubble'));
ALTER TABLE message_packs ADD COLUMN updated_by uuid REFERENCES admin_users(id);
ALTER TABLE message_packs ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();
CREATE INDEX ON message_packs (species, locale, kind, mood);

-- Every saved config is a version. The live one is the most recently published;
-- publishing an older version rolls back.
CREATE TABLE app_config_versions (
  id           bigserial PRIMARY KEY,
  doc          jsonb NOT NULL,
  note         text,
  created_by   uuid REFERENCES admin_users(id),
  created_at   timestamptz NOT NULL DEFAULT now(),
  published_by uuid REFERENCES admin_users(id),
  published_at timestamptz
);
CREATE INDEX ON app_config_versions (published_at DESC NULLS LAST);

-- Removed admins are kept (their uploads and audit history point at them) but can't sign in.
ALTER TABLE admin_users ADD COLUMN removed_at timestamptz;

CREATE TABLE support_notes (
  id         bigserial PRIMARY KEY,
  user_id    uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  admin_id   uuid NOT NULL REFERENCES admin_users(id),
  text       text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON support_notes (user_id, created_at DESC);

-- Updated (at most hourly) when the app fetches its config, i.e. on app open.
ALTER TABLE users ADD COLUMN last_seen_at timestamptz;
ALTER TABLE users ADD COLUMN app_version int;
CREATE INDEX ON users (last_seen_at);
CREATE INDEX ON users (created_at);
CREATE INDEX ON audit_log (at DESC);
CREATE INDEX ON audit_log (target, at DESC);

INSERT INTO feature_flags (key, enabled, rollout_pct, description) VALUES
  ('peek_overlay', true, 100, 'Olli peeking from the screen edge over other apps. Off hides the setting and stops the overlay.'),
  ('sassy_messages', true, 100, 'Reminder lines get a little sassier after snoozes.'),
  ('art_updates', true, 100, 'Download new art published from the admin panel.'),
  ('friends', false, 0, 'Friends tab: add friends by code and send nudges.'),
  ('collection', false, 0, 'Droplets, the collection tab and adopting new buddies.')
ON CONFLICT (key) DO NOTHING;

INSERT INTO app_config_versions (doc, note, published_at) VALUES (
  '{
    "minSupportedVersion": 1,
    "maintenance": { "enabled": false, "message": "" },
    "goal": {
      "mlPerKg": 35,
      "defaultMl": 2000,
      "activityMl": { "LOW": 0, "MODERATE": 350, "HIGH": 700 },
      "climateMl": { "COOL": 0, "TEMPERATE": 0, "HOT": 500, "VERY_HOT": 750 }
    },
    "reminders": { "snoozeMinutes": 10 }
  }',
  'Defaults, same as the app''s built-in values',
  now()
);

-- The app's built-in lines (core/mood MessagePacks.kt), so they can be edited from the panel.
INSERT INTO message_packs (species, mood, locale, kind, text) VALUES
  ('olli', 'TIRED', 'en', 'reminder', '*yawn* Two glasses and I''m awake, promise.'),
  ('olli', 'TIRED', 'en', 'reminder', 'Good morning! My pond is bone dry. Two glasses to start?'),
  ('olli', 'TIRED', 'en', 'reminder', 'Can''t open my eyes until you drink. Rules are rules.'),
  ('olli', 'HAPPY', 'en', 'reminder', 'Splish splash, time for a glass!'),
  ('olli', 'HAPPY', 'en', 'reminder', 'Water break? I''ll keep you company.'),
  ('olli', 'HAPPY', 'en', 'reminder', 'One sip for you, one ripple for me.'),
  ('olli', 'FOOD_COMA', 'en', 'reminder', 'Lunch was great. Now we float... and drink a glass.'),
  ('olli', 'FOOD_COMA', 'en', 'reminder', 'Too full to swim. A glass of water would help us both.'),
  ('olli', 'PLAYFUL', 'en', 'reminder', 'Race you to the bottom of this glass!'),
  ('olli', 'PLAYFUL', 'en', 'reminder', 'Splash break! One glass, then back to fun.'),
  ('olli', 'THIRSTY', 'en', 'reminder', 'My pond is getting shallow... a glass would help!'),
  ('olli', 'THIRSTY', 'en', 'reminder', 'Psst. The fish are asking where the water went.'),
  ('olli', 'THIRSTY', 'en', 'reminder', 'Tiny pond, big dreams. Top me up?'),
  ('olli', 'DUSTY', 'en', 'reminder', 'It''s getting a little dusty in here. Just a sip?'),
  ('olli', 'PROUD', 'en', 'reminder', 'Look at us go! One more glass to finish strong.'),
  ('olli', 'PROUD', 'en', 'reminder', 'Great day so far. Keep the ripples coming!'),
  ('olli', 'CELEBRATING', 'en', 'reminder', 'Pond full! You''re a hydration legend.'),
  ('olli', 'CELEBRATING', 'en', 'reminder', 'Goal smashed! I''m doing happy laps.'),
  ('olli', 'SLEEPY', 'en', 'reminder', 'Zzz... see you in the morning.'),
  ('olli', 'ANY', 'en', 'sassy', 'Snoozed again? My pond has noticed.'),
  ('olli', 'ANY', 'en', 'sassy', 'I''m not saying I''m dramatic, but I''ve been practising my sad eyes. Drink?'),
  ('olli', 'ANY', 'en', 'sassy', 'Third time''s the charm. Glass. Now. Please. 💧'),
  ('olli', 'ANY', 'en', 'sassy', 'Okay, I''ll just sit here. In my puddle. Waiting.'),
  ('olli', 'TIRED', 'en', 'bubble', 'Morning! Two glasses to wake up?'),
  ('olli', 'TIRED', 'en', 'bubble', '*yawn* Water first?'),
  ('olli', 'HAPPY', 'en', 'bubble', 'Quick water break? 💙'),
  ('olli', 'HAPPY', 'en', 'bubble', 'Time for water? 💧'),
  ('olli', 'HAPPY', 'en', 'bubble', 'Sip with me?'),
  ('olli', 'FOOD_COMA', 'en', 'bubble', 'So full... a sip?'),
  ('olli', 'FOOD_COMA', 'en', 'bubble', 'Float and sip? 💧'),
  ('olli', 'PLAYFUL', 'en', 'bubble', 'Splash break? 💦'),
  ('olli', 'PLAYFUL', 'en', 'bubble', 'Race you to the last sip!'),
  ('olli', 'THIRSTY', 'en', 'bubble', 'Time for water? 💧'),
  ('olli', 'THIRSTY', 'en', 'bubble', 'My pond is getting low!'),
  ('olli', 'THIRSTY', 'en', 'bubble', 'Top me up? 🥺'),
  ('olli', 'DUSTY', 'en', 'bubble', 'A little dusty here... sip?'),
  ('olli', 'PROUD', 'en', 'bubble', 'One more to finish strong!'),
  ('olli', 'PROUD', 'en', 'bubble', 'We''re doing great! Sip?'),
  ('olli', 'CELEBRATING', 'en', 'bubble', 'Pond full! You did it! 🎉'),
  ('olli', 'SLEEPY', 'en', 'bubble', 'Zzz...'),
  ('olli', 'ANY', 'en', 'sassy_bubble', 'Snoozed again? 👀'),
  ('olli', 'ANY', 'en', 'sassy_bubble', 'My pond has noticed... 💧'),
  ('olli', 'ANY', 'en', 'sassy_bubble', 'Glass. Now. Please. 🥺');
