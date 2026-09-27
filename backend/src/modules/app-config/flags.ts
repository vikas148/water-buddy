import { createHash } from 'node:crypto';

/** Who a flag is shown to, on top of its rollout %. Every field is optional. */
export interface FlagRules {
  /** Always on for these user IDs (internal testers), even at 0% rollout. */
  userIds?: string[];
  /** Only in these countries (ISO 3166 codes, e.g. "IN"). Empty means everywhere. */
  countries?: string[];
  /** Only for app builds with at least this version code. */
  minAppVersion?: number;
  /** Off until this time (ISO 8601), for scheduled launches. */
  startsAt?: string;
}

export interface Flag {
  key: string;
  enabled: boolean;
  rolloutPct: number;
  rules: FlagRules;
}

export interface FlagContext {
  userId: string;
  country?: string | null;
  appVersion?: number | null;
  now?: Date;
}

/**
 * A stable 0-99 bucket per user and flag. Raising the rollout % only ever adds users,
 * and each flag gets a different slice of users.
 */
export function bucket(flagKey: string, userId: string): number {
  return createHash('sha256').update(`${flagKey}:${userId}`).digest().readUInt32BE(0) % 100;
}

/** Kill switch first, then testers, then targeting rules, then rollout %. */
export function isOn(flag: Flag, ctx: FlagContext): boolean {
  if (!flag.enabled) return false;
  const rules = flag.rules ?? {};
  if (rules.userIds?.includes(ctx.userId)) return true;
  if (rules.startsAt && (ctx.now ?? new Date()) < new Date(rules.startsAt)) return false;
  if (rules.countries?.length && !(ctx.country && rules.countries.includes(ctx.country.toUpperCase()))) return false;
  if (rules.minAppVersion && (ctx.appVersion ?? 0) < rules.minAppVersion) return false;
  return bucket(flag.key, ctx.userId) < flag.rolloutPct;
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Returns cleaned rules, or throws a readable message for the admin panel. */
export function validateRules(input: unknown): FlagRules {
  if (input == null) return {};
  if (typeof input !== 'object' || Array.isArray(input)) throw new Error('Rules must be an object');
  const r = input as Record<string, unknown>;
  const out: FlagRules = {};
  const unknown = Object.keys(r).filter((k) => !['userIds', 'countries', 'minAppVersion', 'startsAt'].includes(k));
  if (unknown.length) throw new Error(`Unknown rule: ${unknown.join(', ')}`);
  if (r.userIds !== undefined) {
    if (!Array.isArray(r.userIds) || !r.userIds.every((id) => typeof id === 'string' && UUID.test(id))) {
      throw new Error('userIds must be a list of user IDs');
    }
    if (r.userIds.length) out.userIds = r.userIds as string[];
  }
  if (r.countries !== undefined) {
    if (!Array.isArray(r.countries) || !r.countries.every((c) => typeof c === 'string' && /^[A-Za-z]{2}$/.test(c))) {
      throw new Error('countries must be two-letter codes like IN or US');
    }
    if (r.countries.length) out.countries = (r.countries as string[]).map((c) => c.toUpperCase());
  }
  if (r.minAppVersion !== undefined && r.minAppVersion !== null) {
    if (!Number.isInteger(r.minAppVersion) || (r.minAppVersion as number) < 1) throw new Error('minAppVersion must be a whole number');
    out.minAppVersion = r.minAppVersion as number;
  }
  if (r.startsAt !== undefined && r.startsAt !== null && r.startsAt !== '') {
    if (typeof r.startsAt !== 'string' || Number.isNaN(Date.parse(r.startsAt))) throw new Error('startsAt must be a date and time');
    out.startsAt = new Date(r.startsAt).toISOString();
  }
  return out;
}
