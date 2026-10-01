-- Message packs: many more of the buddy's lines, in English and Hindi. Campaigns: push messages from
-- the admin panel to groups of users, sent in batches with a weekly limit per user.

-- The original lines (0004), only for a database that has none (a fresh or wiped one), so lines an
-- admin removed on purpose don't come back.
INSERT INTO message_packs (species, mood, locale, kind, text)
SELECT 'olli', v.mood, 'en', v.kind, v.text
FROM (VALUES
  ('TIRED', 'reminder', '*yawn* Two glasses and I''m awake, promise.'),
  ('TIRED', 'reminder', 'Good morning! My pond is bone dry. Two glasses to start?'),
  ('TIRED', 'reminder', 'Can''t open my eyes until you drink. Rules are rules.'),
  ('HAPPY', 'reminder', 'Splish splash, time for a glass!'),
  ('HAPPY', 'reminder', 'Water break? I''ll keep you company.'),
  ('HAPPY', 'reminder', 'One sip for you, one ripple for me.'),
  ('FOOD_COMA', 'reminder', 'Lunch was great. Now we float... and drink a glass.'),
  ('FOOD_COMA', 'reminder', 'Too full to swim. A glass of water would help us both.'),
  ('PLAYFUL', 'reminder', 'Race you to the bottom of this glass!'),
  ('PLAYFUL', 'reminder', 'Splash break! One glass, then back to fun.'),
  ('THIRSTY', 'reminder', 'My pond is getting shallow... a glass would help!'),
  ('THIRSTY', 'reminder', 'Psst. The fish are asking where the water went.'),
  ('THIRSTY', 'reminder', 'Tiny pond, big dreams. Top me up?'),
  ('DUSTY', 'reminder', 'It''s getting a little dusty in here. Just a sip?'),
  ('PROUD', 'reminder', 'Look at us go! One more glass to finish strong.'),
  ('PROUD', 'reminder', 'Great day so far. Keep the ripples coming!'),
  ('CELEBRATING', 'reminder', 'Pond full! You''re a hydration legend.'),
  ('CELEBRATING', 'reminder', 'Goal smashed! I''m doing happy laps.'),
  ('SLEEPY', 'reminder', 'Zzz... see you in the morning.'),
  ('ANY', 'sassy', 'Snoozed again? My pond has noticed.'),
  ('ANY', 'sassy', 'I''m not saying I''m dramatic, but I''ve been practising my sad eyes. Drink?'),
  ('ANY', 'sassy', 'Third time''s the charm. Glass. Now. Please. 💧'),
  ('ANY', 'sassy', 'Okay, I''ll just sit here. In my puddle. Waiting.'),
  ('TIRED', 'bubble', 'Morning! Two glasses to wake up?'),
  ('TIRED', 'bubble', '*yawn* Water first?'),
  ('HAPPY', 'bubble', 'Quick water break? 💙'),
  ('HAPPY', 'bubble', 'Time for water? 💧'),
  ('HAPPY', 'bubble', 'Sip with me?'),
  ('FOOD_COMA', 'bubble', 'So full... a sip?'),
  ('FOOD_COMA', 'bubble', 'Float and sip? 💧'),
  ('PLAYFUL', 'bubble', 'Splash break? 💦'),
  ('PLAYFUL', 'bubble', 'Race you to the last sip!'),
  ('THIRSTY', 'bubble', 'Time for water? 💧'),
  ('THIRSTY', 'bubble', 'My pond is getting low!'),
  ('THIRSTY', 'bubble', 'Top me up? 🥺'),
  ('DUSTY', 'bubble', 'A little dusty here... sip?'),
  ('PROUD', 'bubble', 'One more to finish strong!'),
  ('PROUD', 'bubble', 'We''re doing great! Sip?'),
  ('CELEBRATING', 'bubble', 'Pond full! You did it! 🎉'),
  ('SLEEPY', 'bubble', 'Zzz...'),
  ('ANY', 'sassy_bubble', 'Snoozed again? 👀'),
  ('ANY', 'sassy_bubble', 'My pond has noticed... 💧'),
  ('ANY', 'sassy_bubble', 'Glass. Now. Please. 🥺')
) AS v(mood, kind, text)
WHERE NOT EXISTS (SELECT 1 FROM message_packs);

-- New lines. Skipped if the same line is already there. After-snooze lines are used in order, so the
-- new English ones become the 5th to 8th snooze.
INSERT INTO message_packs (species, mood, locale, kind, text)
SELECT 'olli', v.mood, v.locale, v.kind, v.text
FROM (VALUES
  -- English reminders
  ('TIRED', 'en', 'reminder', 'Rise and sip! The first glass is the best glass.'),
  ('TIRED', 'en', 'reminder', 'My eyes are open... mostly. A glass of water would finish the job.'),
  ('TIRED', 'en', 'reminder', 'Morning check: sun is up, pond is low. Glass time?'),
  ('TIRED', 'en', 'reminder', 'Before the tea or coffee, one glass of water for me? Pretty please.'),
  ('TIRED', 'en', 'reminder', 'New day, fresh pond. Let''s start with a glass.'),
  ('HAPPY', 'en', 'reminder', 'Pond report: calm and happy. A glass keeps it that way!'),
  ('HAPPY', 'en', 'reminder', 'Tiny reminder from your favourite pond buddy: sip, sip!'),
  ('HAPPY', 'en', 'reminder', 'You + water = my favourite combo. Glass time?'),
  ('HAPPY', 'en', 'reminder', 'The hydration station is open. One glass, please!'),
  ('HAPPY', 'en', 'reminder', 'I saved you a spot by the pond. Bring a glass?'),
  ('FOOD_COMA', 'en', 'reminder', 'Big lunch? A glass of water helps it settle.'),
  ('FOOD_COMA', 'en', 'reminder', 'I had too many snacks too. Water break together?'),
  ('FOOD_COMA', 'en', 'reminder', 'Afternoon slump? A cool glass of water is the fix.'),
  ('FOOD_COMA', 'en', 'reminder', 'Belly full, pond low. Let''s even things out with a glass.'),
  ('PLAYFUL', 'en', 'reminder', 'Cannonball! Okay, your turn: one glass of water.'),
  ('PLAYFUL', 'en', 'reminder', 'Bet you can''t finish a glass before I swim a lap!'),
  ('PLAYFUL', 'en', 'reminder', 'Afternoon splash party. Entry fee: one glass.'),
  ('PLAYFUL', 'en', 'reminder', 'I invented a game. It''s called Drink A Glass, and you win every time!'),
  ('THIRSTY', 'en', 'reminder', 'The lily pads are getting crunchy. A glass, maybe?'),
  ('THIRSTY', 'en', 'reminder', 'My pond could really use a refill. Your glass, my splash!'),
  ('THIRSTY', 'en', 'reminder', 'Low water alert! One glass puts us back on track.'),
  ('THIRSTY', 'en', 'reminder', 'We''re a little behind today. One glass now and we catch up.'),
  ('THIRSTY', 'en', 'reminder', 'Plot twist: you drink a glass and we both feel better.'),
  ('DUSTY', 'en', 'reminder', 'Hello? Is that you? I kept the pond warm. A glass to say hi?'),
  ('DUSTY', 'en', 'reminder', 'I missed you! Come back for one glass and a splash.'),
  ('DUSTY', 'en', 'reminder', 'The fish asked about you. Let''s show them a full glass.'),
  ('DUSTY', 'en', 'reminder', 'Long time no sip! I''m still here, waiting by the pond.'),
  ('PROUD', 'en', 'reminder', 'Almost there! One more glass and the pond is full.'),
  ('PROUD', 'en', 'reminder', 'You''ve been amazing today. Let''s finish with a glass.'),
  ('PROUD', 'en', 'reminder', 'Evening check: so close to the goal. One more?'),
  ('PROUD', 'en', 'reminder', 'I''m telling all the fish how well you''re doing. One more glass?'),
  ('SLEEPY', 'en', 'reminder', 'Time to wind down. Sleep well, see you tomorrow! 🌙'),
  ('SLEEPY', 'en', 'reminder', 'Shh... the pond is resting. Sweet dreams!'),
  ('CELEBRATING', 'en', 'reminder', 'Goal reached! The fish are throwing a party. 🎉'),
  ('CELEBRATING', 'en', 'reminder', 'Full pond, happy buddy. You did that!'),
  ('CELEBRATING', 'en', 'reminder', 'Hydration hero! Anything more today is a bonus.'),
  -- English, after snoozes (in order)
  ('ANY', 'en', 'sassy', 'Fun fact: snoozing doesn''t fill the pond. I checked.'),
  ('ANY', 'en', 'sassy', 'I''ve started writing a song called "The Glass That Never Came".'),
  ('ANY', 'en', 'sassy', 'New deal: one glass and I stop being dramatic. Maybe.'),
  ('ANY', 'en', 'sassy', 'This is my last reminder... until the next one. Glass? 💧'),
  -- English speech bubbles (40 characters at most)
  ('TIRED', 'en', 'bubble', 'Rise and sip! ☀️'),
  ('TIRED', 'en', 'bubble', 'Morning glass? 🥱'),
  ('HAPPY', 'en', 'bubble', 'Sip, sip, hooray! 💙'),
  ('HAPPY', 'en', 'bubble', 'Glass time? I''ll wait 😊'),
  ('FOOD_COMA', 'en', 'bubble', 'Water helps lunch settle 💧'),
  ('FOOD_COMA', 'en', 'bubble', 'Full belly, low pond 😅'),
  ('PLAYFUL', 'en', 'bubble', 'Splash party? Bring a glass!'),
  ('PLAYFUL', 'en', 'bubble', 'I swim, you sip. Go! 🏊'),
  ('THIRSTY', 'en', 'bubble', 'Pond''s getting low 💧'),
  ('THIRSTY', 'en', 'bubble', 'Refill me? 🥺'),
  ('THIRSTY', 'en', 'bubble', 'Just one glass? 💧'),
  ('DUSTY', 'en', 'bubble', 'I missed you! Sip? 💙'),
  ('DUSTY', 'en', 'bubble', 'Long time no sip! 👋'),
  ('PROUD', 'en', 'bubble', 'So close! One more? 💪'),
  ('PROUD', 'en', 'bubble', 'Almost a full pond! 🌊'),
  ('CELEBRATING', 'en', 'bubble', 'Goal smashed! 🎉'),
  ('CELEBRATING', 'en', 'bubble', 'Full pond! You rock! 💙'),
  ('SLEEPY', 'en', 'bubble', 'Sweet dreams 🌙'),
  ('SLEEPY', 'en', 'bubble', 'Shh... pond is resting 💤'),
  ('ANY', 'en', 'sassy_bubble', 'Still waiting... 👀💧'),
  ('ANY', 'en', 'sassy_bubble', 'The fish are watching 🐟'),
  ('ANY', 'en', 'sassy_bubble', 'One sip, then I''ll stop 😇'),
  -- Hindi reminders
  ('TIRED', 'hi', 'reminder', 'गुड मॉर्निंग! दिन की शुरुआत दो गिलास पानी से करें?'),
  ('TIRED', 'hi', 'reminder', '*उबासी* बस एक गिलास पानी, और मेरी नींद पूरी खुल जाएगी।'),
  ('TIRED', 'hi', 'reminder', 'सुबह हो गई! तालाब थोड़ा खाली है, एक गिलास पानी हो जाए?'),
  ('HAPPY', 'hi', 'reminder', 'पानी पीने का समय! मैं भी साथ हूँ। 💧'),
  ('HAPPY', 'hi', 'reminder', 'एक घूँट आपका, एक लहर मेरी।'),
  ('HAPPY', 'hi', 'reminder', 'छोटा-सा ब्रेक लीजिए और एक गिलास पानी पी लीजिए!'),
  ('FOOD_COMA', 'hi', 'reminder', 'खाना बढ़िया था! अब एक गिलास पानी हो जाए?'),
  ('FOOD_COMA', 'hi', 'reminder', 'पेट भरा है, तालाब खाली। एक गिलास से हिसाब बराबर करें?'),
  ('PLAYFUL', 'hi', 'reminder', 'रेस लगाते हैं! देखें गिलास पहले कौन खत्म करता है।'),
  ('PLAYFUL', 'hi', 'reminder', 'छपाक! पानी का ब्रेक, फिर से मस्ती।'),
  ('THIRSTY', 'hi', 'reminder', 'मेरा तालाब कम हो रहा है... एक गिलास पानी?'),
  ('THIRSTY', 'hi', 'reminder', 'मछलियाँ पूछ रही हैं कि पानी कहाँ गया। 🐟'),
  ('THIRSTY', 'hi', 'reminder', 'आज थोड़ा पीछे हैं। एक गिलास, और हम फिर से ट्रैक पर!'),
  ('DUSTY', 'hi', 'reminder', 'अरे, आप आ गए! मैंने आपको बहुत याद किया। एक घूँट?'),
  ('DUSTY', 'hi', 'reminder', 'बहुत दिन हो गए! एक गिलास पानी के साथ फिर से शुरू करें?'),
  ('PROUD', 'hi', 'reminder', 'वाह, क्या दिन है! बस एक गिलास और।'),
  ('PROUD', 'hi', 'reminder', 'आज का लक्ष्य बहुत पास है। एक गिलास और पी लें?'),
  ('SLEEPY', 'hi', 'reminder', 'शुभ रात्रि! कल सुबह मिलते हैं। 🌙'),
  ('CELEBRATING', 'hi', 'reminder', 'लक्ष्य पूरा! तालाब भर गया, आप कमाल हैं! 🎉'),
  ('CELEBRATING', 'hi', 'reminder', 'आज का गोल हो गया! खुशी के मारे तालाब में छपाक-छपाक!'),
  -- Hindi, after snoozes (in order)
  ('ANY', 'hi', 'sassy', 'फिर से स्नूज़? मेरे तालाब ने नोटिस कर लिया है। 👀'),
  ('ANY', 'hi', 'sassy', 'ड्रामा नहीं, बस उदास आँखों की प्रैक्टिस चल रही है। एक गिलास?'),
  ('ANY', 'hi', 'sassy', 'तीसरी बार... गिलास। अभी। प्लीज़। 💧'),
  ('ANY', 'hi', 'sassy', 'कोई बात नहीं, इंतज़ार कर लेंगे... अपने छोटे से तालाब में। 💧'),
  -- Hindi speech bubbles
  ('TIRED', 'hi', 'bubble', 'सुबह का पहला गिलास? ☀️'),
  ('TIRED', 'hi', 'bubble', 'उठिए, पानी पीजिए! 🥱'),
  ('HAPPY', 'hi', 'bubble', 'पानी ब्रेक? 💙'),
  ('HAPPY', 'hi', 'bubble', 'एक घूँट साथ में? 💧'),
  ('FOOD_COMA', 'hi', 'bubble', 'पेट भरा, अब पानी? 💧'),
  ('PLAYFUL', 'hi', 'bubble', 'छपाक ब्रेक? 💦'),
  ('PLAYFUL', 'hi', 'bubble', 'रेस लगाएँ? 🏁'),
  ('THIRSTY', 'hi', 'bubble', 'तालाब खाली हो रहा है! 💧'),
  ('THIRSTY', 'hi', 'bubble', 'एक गिलास? 🥺'),
  ('DUSTY', 'hi', 'bubble', 'आपकी याद आई! 💙'),
  ('PROUD', 'hi', 'bubble', 'बस एक और! 💪'),
  ('CELEBRATING', 'hi', 'bubble', 'गोल पूरा! 🎉'),
  ('SLEEPY', 'hi', 'bubble', 'शुभ रात्रि 🌙'),
  ('ANY', 'hi', 'sassy_bubble', 'फिर से स्नूज़? 👀'),
  ('ANY', 'hi', 'sassy_bubble', 'तालाब देख रहा है... 💧'),
  ('ANY', 'hi', 'sassy_bubble', 'गिलास। अभी। प्लीज़। 🥺')
) AS v(mood, locale, kind, text)
WHERE NOT EXISTS (
  SELECT 1 FROM message_packs m
  WHERE m.species = 'olli' AND m.mood = v.mood AND m.locale = v.locale AND m.kind = v.kind AND m.text = v.text
);

-- Campaigns: the unused schedule/stats columns become real ones.
ALTER TABLE campaigns DROP COLUMN schedule;
ALTER TABLE campaigns DROP COLUMN stats;
ALTER TABLE campaigns ADD CONSTRAINT campaigns_status_valid CHECK (status IN ('draft', 'scheduled', 'sending', 'sent', 'canceled'));
-- When to start sending; null for a draft.
ALTER TABLE campaigns ADD COLUMN scheduled_at timestamptz;
ALTER TABLE campaigns ADD COLUMN started_at timestamptz;
ALTER TABLE campaigns ADD COLUMN finished_at timestamptz;
-- Sending goes through matching users in id order; the last one done, so a stopped run carries on.
ALTER TABLE campaigns ADD COLUMN cursor_user uuid;
ALTER TABLE campaigns ADD COLUMN sent int NOT NULL DEFAULT 0;
-- Matched, but over the weekly limit or without a phone that can get pushes.
ALTER TABLE campaigns ADD COLUMN skipped int NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN failed int NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN created_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE campaigns ADD COLUMN updated_by uuid REFERENCES admin_users(id);
ALTER TABLE campaigns ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();
CREATE INDEX ON campaigns (status, scheduled_at);

CREATE INDEX ON notification_sends (template_or_campaign_id) WHERE source = 'campaign';
