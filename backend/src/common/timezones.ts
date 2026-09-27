import { Pool, PoolClient } from 'pg';

/**
 * Old zone names that phones still report (Android says "Asia/Calcutta"), mapped to their
 * current names. Some Postgres builds ship without the old names, and every query that turns
 * a time into the user's local day would then fail. Keep in step with db/migrations.
 */
export const LEGACY_ZONES: Record<string, string> = {
  'Asia/Calcutta': 'Asia/Kolkata',
  'Asia/Katmandu': 'Asia/Kathmandu',
  'Asia/Dacca': 'Asia/Dhaka',
  'Asia/Thimbu': 'Asia/Thimphu',
  'Asia/Rangoon': 'Asia/Yangon',
  'Asia/Saigon': 'Asia/Ho_Chi_Minh',
  'Asia/Ujung_Pandang': 'Asia/Makassar',
  'Asia/Ulan_Bator': 'Asia/Ulaanbaatar',
  'Asia/Macao': 'Asia/Macau',
  'Asia/Chongqing': 'Asia/Shanghai',
  'Asia/Chungking': 'Asia/Shanghai',
  'Asia/Harbin': 'Asia/Shanghai',
  'Asia/Kashgar': 'Asia/Urumqi',
  'Asia/Tel_Aviv': 'Asia/Jerusalem',
  'Asia/Istanbul': 'Europe/Istanbul',
  'Europe/Kiev': 'Europe/Kyiv',
  'Europe/Uzhgorod': 'Europe/Kyiv',
  'Europe/Zaporozhye': 'Europe/Kyiv',
  'America/Buenos_Aires': 'America/Argentina/Buenos_Aires',
  'America/Indianapolis': 'America/Indiana/Indianapolis',
  'America/Louisville': 'America/Kentucky/Louisville',
  'America/Godthab': 'America/Nuuk',
  'Atlantic/Faeroe': 'Atlantic/Faroe',
  'Pacific/Truk': 'Pacific/Chuuk',
  'Pacific/Ponape': 'Pacific/Pohnpei',
  'Pacific/Enderbury': 'Pacific/Kanton',
  'US/Eastern': 'America/New_York',
  'US/Central': 'America/Chicago',
  'US/Mountain': 'America/Denver',
  'US/Pacific': 'America/Los_Angeles',
  'GB': 'Europe/London',
};

const known = new Map<string, string | null>();

/** The zone name to store, or null when Postgres doesn't know it (then keep the old one). */
export async function resolveTimeZone(db: Pool | PoolClient, tz: string): Promise<string | null> {
  const candidate = LEGACY_ZONES[tz] ?? tz;
  if (!known.has(candidate)) {
    const { rows } = await db.query('SELECT name FROM pg_timezone_names WHERE name = $1', [candidate]);
    known.set(candidate, rows[0]?.name ?? null);
  }
  return known.get(candidate) ?? null;
}
