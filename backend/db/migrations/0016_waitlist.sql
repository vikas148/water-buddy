-- People who signed up on the waitlist page (web/) before the app is on Google Play.
-- Used only to tell them when it launches; removed on request (admin panel, Waitlist).
CREATE TABLE waitlist (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  email       text NOT NULL,
  name        text,
  -- The buddy they reserved.
  buddy       text NOT NULL DEFAULT 'koi' CHECK (buddy IN ('koi', 'olli')),
  -- Where the link was shared (?src=ig, yt, ...), and the friend who shared it (?ref=).
  source      text,
  referred_by text,
  -- Their own code for sharing the page with friends.
  ref_code    text NOT NULL UNIQUE,
  created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX waitlist_email ON waitlist (lower(email));
CREATE INDEX waitlist_created ON waitlist (created_at);
CREATE INDEX waitlist_referred ON waitlist (referred_by) WHERE referred_by IS NOT NULL;
