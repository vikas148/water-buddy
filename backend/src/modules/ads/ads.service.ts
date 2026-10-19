import { BadRequestException, ForbiddenException, HttpException, HttpStatus, Inject, Injectable } from '@nestjs/common';
import { Pool, PoolClient } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';
import { BillingService } from '../billing/billing.service';
import { ProgressService } from '../logs/progress.service';
import { AdsSettings, adsFor, ClientAds, clockOf, describeSlots, NO_ADS, nextSlot, slotAt, validateAdsSettings, withDefaults } from './ads-settings';

const CACHE_MS = 15_000;

/** Rewarded ads watched since the start of the user's day, in their time zone. */
const REWARDS_TODAY_SQL = `
  SELECT count(*)::int AS n FROM wallet_txns w, users u
  WHERE u.id = $1 AND w.user_id = u.id AND w.reason = 'ad_reward'
    AND w.created_at >= (date_trunc('day', now() AT TIME ZONE u.tz) AT TIME ZONE u.tz)`;

/** The user's time now, and today's rewarded ads (their times and the last one), in their time zone. */
const REWARD_DAY_SQL = `
  SELECT to_char(now() AT TIME ZONE u.tz, 'HH24:MI') AS local_now,
         COALESCE(array_agg(to_char(w.created_at AT TIME ZONE u.tz, 'HH24:MI')) FILTER (WHERE w.id IS NOT NULL), '{}') AS times,
         extract(epoch FROM now() - max(w.created_at))::float AS seconds_since_last
  FROM users u
  LEFT JOIN wallet_txns w ON w.user_id = u.id AND w.reason = 'ad_reward'
    AND w.created_at >= (date_trunc('day', now() AT TIME ZONE u.tz) AT TIME ZONE u.tz)
  WHERE u.id = $1
  GROUP BY u.tz`;

const tooMany = (message: string) => new HttpException(message, HttpStatus.TOO_MANY_REQUESTS);

/** Ads: the settings from the admin panel, what each user gets, and Droplets for rewarded ads. */
@Injectable()
export class AdsService {
  private cached: { settings: AdsSettings; at: number } | null = null;

  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly billing: BillingService,
    private readonly progress: ProgressService,
    private readonly audit: AuditService,
  ) {}

  async settings(): Promise<AdsSettings> {
    if (this.cached && Date.now() - this.cached.at < CACHE_MS) return this.cached.settings;
    const { rows } = await this.db.query<{ settings: AdsSettings }>('SELECT settings FROM ads_settings WHERE id = 1');
    const settings = withDefaults(rows[0]?.settings);
    this.cached = { settings, at: Date.now() };
    return settings;
  }

  /** The ads for this user, for /v1/config. [country] is where they live; [premium] from billing. */
  async forUser(userId: string, country: string | null, premium: boolean): Promise<ClientAds> {
    const s = await this.settings();
    if (!s.enabled || premium) return NO_ADS;
    const { rows } = await this.db.query<{ created_at: Date }>('SELECT created_at FROM users WHERE id = $1', [userId]);
    if (!rows[0]) return NO_ADS;
    const rewardsToday = s.rewarded.enabled ? (await this.db.query(REWARDS_TODAY_SQL, [userId])).rows[0].n : 0;
    return adsFor(s, { userId, country, premium, createdAt: rows[0].created_at }, rewardsToday);
  }

  /** A rewarded ad was watched to the end: its Droplets, within the limits and ad hours set in the admin panel. */
  async reward(userId: string): Promise<{ granted: number; droplets: number; remainingToday: number }> {
    const premium = (await this.billing.entitlement(userId)).premium;
    const { rows: u } = await this.db.query<{ country: string | null }>('SELECT country FROM users WHERE id = $1', [userId]);
    const rewarded = (await this.forUser(userId, u[0]?.country ?? null, premium)).rewarded;
    if (!rewarded) throw new ForbiddenException('Rewarded ads are off for this account');
    const client = await this.db.connect();
    try {
      await client.query('BEGIN');
      // One claim at a time per user, so two at once can't both fit under the limits.
      await client.query("SELECT pg_advisory_xact_lock(hashtext('ad_reward:' || $1))", [userId]);
      const today = await this.rewardDay(client, userId);
      if (today.times.length >= rewarded.perDay) throw tooMany("That's all the rewarded ads for today. Come back tomorrow!");
      if (today.secondsSinceLast !== null && today.secondsSinceLast < rewarded.minSecondsBetween) throw tooMany('Too quick: wait a little before the next one.');
      if (rewarded.slots.length) {
        const slot = slotAt(today.localNow, rewarded.slots);
        const next = nextSlot(today.localNow, rewarded.slots);
        const nextText = next ? `Next one ${next.tomorrow ? 'tomorrow ' : ''}at ${clockOf(next.slot.from)}.` : '';
        if (!slot) throw tooMany(`Rewarded ads are on at ${describeSlots(rewarded.slots)}. ${nextText}`.trim());
        if (rewarded.perSlot > 0 && today.times.filter((t) => slotAt(t, [slot])).length >= rewarded.perSlot) {
          throw tooMany(`That's the ad for now. ${nextText}`.trim());
        }
      }
      await client.query("INSERT INTO wallet_txns (user_id, delta, reason) VALUES ($1, $2, 'ad_reward')", [userId, rewarded.droplets]);
      await client.query('COMMIT');
      return { granted: rewarded.droplets, droplets: await this.progress.balance(userId), remainingToday: rewarded.perDay - today.times.length - 1 };
    } catch (e) {
      await client.query('ROLLBACK');
      throw e;
    } finally {
      client.release();
    }
  }

  private async rewardDay(db: PoolClient, userId: string) {
    const { rows } = await db.query<{ local_now: string; times: string[]; seconds_since_last: number | null }>(REWARD_DAY_SQL, [userId]);
    return { localNow: rows[0].local_now, times: rows[0].times, secondsSinceLast: rows[0].seconds_since_last };
  }

  // --- Admin panel ----------------------------------------------------------------------

  async forAdmin() {
    const { rows } = await this.db.query(
      `SELECT s.settings, s.updated_at, a.email AS updated_by FROM ads_settings s LEFT JOIN admin_users a ON a.id = s.updated_by WHERE s.id = 1`,
    );
    const { rows: stats } = await this.db.query(
      `SELECT count(*) FILTER (WHERE created_at > now() - interval '1 day')::int AS rewards_24h,
              count(*)::int AS rewards_7d, COALESCE(sum(delta), 0)::int AS droplets_7d,
              count(DISTINCT user_id)::int AS viewers_7d
       FROM wallet_txns WHERE reason = 'ad_reward' AND created_at > now() - interval '7 days'`,
    );
    const s = stats[0];
    return {
      settings: withDefaults(rows[0]?.settings),
      updatedAt: rows[0]?.updated_at ?? null,
      updatedBy: rows[0]?.updated_by ?? null,
      stats: { rewards24h: s.rewards_24h, rewards7d: s.rewards_7d, droplets7d: s.droplets_7d, viewers7d: s.viewers_7d },
    };
  }

  async save(input: unknown, reason: string, admin: AdminUser) {
    let next: AdsSettings;
    try {
      next = validateAdsSettings(input);
    } catch (e) {
      throw new BadRequestException(e instanceof Error ? e.message : String(e));
    }
    const before = (await this.forAdmin()).settings;
    await this.db.query(
      `INSERT INTO ads_settings (id, settings, updated_at, updated_by) VALUES (1, $1, now(), $2)
       ON CONFLICT (id) DO UPDATE SET settings = EXCLUDED.settings, updated_at = now(), updated_by = EXCLUDED.updated_by`,
      [next, admin.id],
    );
    const action = before.enabled && !next.enabled ? 'ads.off' : 'ads.update';
    await this.audit.record({ adminId: admin.id, action, target: 'ads', reason, before, after: next });
    this.cached = null;
    return this.forAdmin();
  }
}
