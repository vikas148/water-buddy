import { timingSafeEqual } from 'node:crypto';

/** Constant-time compare of a shared secret (cron token, webhook token); false when it isn't configured. */
export function secretMatches(given: string | undefined, expected: string | undefined) {
  if (!given || !expected) return false;
  const a = Buffer.from(given);
  const b = Buffer.from(expected);
  return a.length === b.length && timingSafeEqual(a, b);
}
