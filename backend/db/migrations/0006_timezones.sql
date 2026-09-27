-- Phones report some zones by their old names ("Asia/Calcutta"), which not every Postgres
-- build knows. The API now stores current names (src/common/timezones.ts); fix rows saved before.
UPDATE users SET tz = CASE tz
  WHEN 'Asia/Calcutta' THEN 'Asia/Kolkata'
  WHEN 'Asia/Katmandu' THEN 'Asia/Kathmandu'
  WHEN 'Asia/Dacca' THEN 'Asia/Dhaka'
  WHEN 'Asia/Thimbu' THEN 'Asia/Thimphu'
  WHEN 'Asia/Rangoon' THEN 'Asia/Yangon'
  WHEN 'Asia/Saigon' THEN 'Asia/Ho_Chi_Minh'
  WHEN 'Europe/Kiev' THEN 'Europe/Kyiv'
  WHEN 'America/Buenos_Aires' THEN 'America/Argentina/Buenos_Aires'
  ELSE tz END
WHERE tz IN ('Asia/Calcutta', 'Asia/Katmandu', 'Asia/Dacca', 'Asia/Thimbu', 'Asia/Rangoon', 'Asia/Saigon', 'Europe/Kiev', 'America/Buenos_Aires');

-- Anything else the database can't use would break every "today" query for that user.
UPDATE users SET tz = 'UTC' WHERE tz NOT IN (SELECT name FROM pg_timezone_names);
