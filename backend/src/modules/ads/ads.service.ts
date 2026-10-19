import { BadRequestException, ForbiddenException, HttpException, HttpStatus, Inject, Injectable } from '@nestjs/common';
import { Pool } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';
import { BillingService } from '../billing/billing.service';
import { ProgressService } from '../logs/progress.service';
import { AdsSettings, adsFor, ClientAds, DEFAULT_ADS, NO_ADS, validateAdsSettings } from './ads-settings';

const CACHE_MS = 15_000;
/** Two rewards closer together than this can't both be real ads. */
const MIN_REWARD_GAP_S = 20;

/** Rewarded ads watched since the start of the user's day, in their time zone. */
const REWARDS_TODAY_SQL = `
  SELECT count(*)::int AS n FROM wallet_txns w, users u
  WHERE u.id = $1 AND w.user_id = u.id AND w.reason = 'ad_reward'
    AND w.created_at >= (date_trunc('day', now() AT TIME ZONE u.tz) AT TIME ZONE u.tz)`;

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
    const settings = rows[0]?.settings ?? DEFAULT_ADS;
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

  /** A rewarded ad was watched to the end: its Droplets, within today's limit. */
  async reward(userId: string): Promise<{ granted: number; droplets: number; remainingToday: number }> {
    const premium = (await this.billing.entitlement(userId)).premium;
    const { rows: u } = await this.db.query<{ country: string | null }>('SELECT country FROM users WHERE id = $1', [userId]);
    const ads = await this.forUser(userId, u[0]?.country ?? null, premium);
    if (!ads.rewarded) throw new ForbiddenException('Rewarded ads are off for this account');
    const client = await this.db.connect();
    try {
      await client.query('BEGIN');
      // One claim at a time per user, so two at once can't both fit under the limit.
      await client.query("SELECT pg_advisory_xact_lock(hashtext('ad_reward:' || $1))", [userId]);
      const today = (await client.query(REWARDS_TODAY_SQL, [userId])).rows[0].n as number;
      if (today >= ads.rewarded.perDay) throw new HttpException("That's all the rewarded ads for today. Come back tomorrow!", HttpStatus.TOO_MANY_REQUESTS);
      const { rows: last } = await client.query(
        "SELECT 1 FROM wallet_txns WHERE user_id = $1 AND reason = 'ad_reward' AND created_at > now() - make_interval(secs => $2)",
        [userId, MIN_REWARD_GAP_S],
      );
      if (last[0]) throw new HttpException('Too quick: wait a moment before the next one.', HttpStatus.TOO_MANY_REQUESTS);
      await client.query("INSERT INTO wallet_txns (user_id, delta, reason) VALUES ($1, $2, 'ad_reward')", [userId, ads.rewarded.droplets]);
      await client.query('COMMIT');
      return { granted: ads.rewarded.droplets, droplets: await this.progress.balance(userId), remainingToday: ads.rewarded.perDay - today - 1 };
    } catch (e) {
      await client.query('ROLLBACK');
      throw e;
    } finally {
      client.release();
    }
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
      settings: (rows[0]?.settings as AdsSettings) ?? DEFAULT_ADS,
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

  /** Other server instances pick up a change within CACHE_MS; this one at once. */
  invalidate() {
    this.cached = null;
  }
}
