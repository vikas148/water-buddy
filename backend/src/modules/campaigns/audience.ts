import { BadRequestException } from '@nestjs/common';
import { ENTITLED_STATES } from '../billing/billing.service';

/**
 * A group of users, used by campaigns ("who gets it") and the admin panel's user list (filters).
 * Every condition given must hold; none means everyone.
 */
export interface Audience {
  /** Two-letter country codes: where users live (picked in the app, else worked out from the phone). */
  countries?: string[];
  minAppVersion?: number;
  premium?: 'premium' | 'free';
  /** Logged water at least once in the last N days. */
  activeWithinDays?: number;
  /** Hasn't opened the app for N days or more (win-back). */
  inactiveForDays?: number;
  /** Joined in the last N days. */
  joinedWithinDays?: number;
  /** Only these users (internal IDs). */
  userIds?: string[];
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const days = (v: unknown, name: string) => {
  if (v === undefined || v === null || v === '') return undefined;
  const n = Number(v);
  if (!Number.isInteger(n) || n < 1 || n > 365) throw new BadRequestException(`${name}: 1 to 365 days`);
  return n;
};

/** Checks and tidies an audience from the panel. */
export function cleanAudience(a: Audience | undefined, maxUsers = 1000): Audience {
  if (!a || typeof a !== 'object') return {};
  const out: Audience = {};
  if (Array.isArray(a.countries) && a.countries.length) {
    const codes = a.countries.map((c) => String(c).trim().toUpperCase()).filter(Boolean);
    if (codes.some((c) => !/^[A-Z]{2}$/.test(c))) throw new BadRequestException('Countries: two-letter codes like IN');
    out.countries = [...new Set(codes)];
  }
  if (a.minAppVersion !== undefined && a.minAppVersion !== null && String(a.minAppVersion) !== '') {
    if (!Number.isInteger(Number(a.minAppVersion)) || Number(a.minAppVersion) < 1) throw new BadRequestException('App version: a whole number');
    out.minAppVersion = Number(a.minAppVersion);
  }
  if (a.premium) {
    if (a.premium !== 'premium' && a.premium !== 'free') throw new BadRequestException('Premium: premium or free');
    out.premium = a.premium;
  }
  const active = days(a.activeWithinDays, 'Active within');
  const inactive = days(a.inactiveForDays, 'Away for');
  const joined = days(a.joinedWithinDays, 'Joined within');
  if (active) out.activeWithinDays = active;
  if (inactive) out.inactiveForDays = inactive;
  if (joined) out.joinedWithinDays = joined;
  if (Array.isArray(a.userIds) && a.userIds.length) {
    const ids = [...new Set(a.userIds.map((u) => String(u).trim()).filter(Boolean))];
    if (ids.some((u) => !UUID.test(u))) throw new BadRequestException('User IDs: the long IDs from user pages');
    if (ids.length > maxUsers) throw new BadRequestException(`At most ${maxUsers} users`);
    out.userIds = ids;
  }
  return out;
}

/** SQL that is true for users (table `u`) with Premium right now, from Play or a promo. */
export function premiumSql(params: unknown[]): string {
  params.push(ENTITLED_STATES);
  const states = `$${params.length}`;
  return `(EXISTS (SELECT 1 FROM subscriptions s WHERE s.user_id = u.id AND s.state = ANY(${states}::text[]) AND (s.expires_at IS NULL OR s.expires_at > now()))
      OR EXISTS (SELECT 1 FROM promo_entitlements pe WHERE pe.user_id = u.id AND pe.revoked_at IS NULL AND pe.expires_at > now()))`;
}

/** The audience as SQL conditions on `u` (status not included); adds its values to [params]. */
export function audienceConditions(a: Audience, params: unknown[]): string[] {
  const p = (v: unknown) => {
    params.push(v);
    return `$${params.length}`;
  };
  const where: string[] = [];
  if (a.countries?.length) where.push(`upper(u.country) = ANY(${p(a.countries)}::text[])`);
  if (a.minAppVersion) where.push(`u.app_version >= ${p(a.minAppVersion)}`);
  if (a.joinedWithinDays) where.push(`u.created_at > now() - make_interval(days => ${p(a.joinedWithinDays)})`);
  if (a.activeWithinDays) {
    where.push(`EXISTS (SELECT 1 FROM daily_totals t WHERE t.user_id = u.id AND t.total_ml > 0 AND t.day >= current_date - ${p(a.activeWithinDays)}::int)`);
  }
  if (a.inactiveForDays) where.push(`COALESCE(u.last_seen_at, u.created_at) < now() - make_interval(days => ${p(a.inactiveForDays)})`);
  if (a.premium) {
    const premium = premiumSql(params);
    where.push(a.premium === 'premium' ? premium : `NOT ${premium}`);
  }
  if (a.userIds?.length) where.push(`u.id = ANY(${p(a.userIds)}::uuid[])`);
  return where;
}

/** Who a campaign can reach: active accounts matching the audience. */
export function audienceSql(a: Audience, params: unknown[]): string {
  return ["u.status = 'active'", ...audienceConditions(a, params)].join(' AND ');
}
