import { Inject, Injectable } from '@nestjs/common';
import { createHash } from 'node:crypto';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';
import { ClientAds } from '../ads/ads-settings';
import { AdsService } from '../ads/ads.service';
import { BillingService, Entitlement } from '../billing/billing.service';
import { AppConfigDoc, DEFAULT_CONFIG } from './config-doc';
import { pickVariant, Variant } from './experiments';
import { Flag, FlagRules, isOn } from './flags';
import { isSassy } from './messages';

interface MessageRow {
  mood: string;
  locale: string;
  kind: string;
  text: string;
  weight: number;
}

interface Snapshot {
  flags: Flag[];
  messages: MessageRow[];
  config: AppConfigDoc;
  experiments: { key: string; variants: Variant[] }[];
  loadedAt: number;
}

export interface Line {
  text: string;
  weight: number;
}

/** What GET /v1/config returns; the Android app caches it and falls back to built-in values. */
export interface ClientConfig {
  flags: Record<string, boolean>;
  /** Running experiments and this user's variant in each. */
  experiments: Record<string, string>;
  /** Premium status, so it follows the account across phones. */
  premium: Entitlement;
  /** The ads this user gets (admin panel → Ads); none for Premium. */
  ads: ClientAds;
  config: AppConfigDoc;
  messages: {
    reminder: Record<string, Line[]>;
    sassy: Line[];
    bubble: Record<string, Line[]>;
    sassyBubble: Line[];
  };
}

export interface ClientContext {
  userId: string;
  country?: string | null;
  appVersion?: number | null;
  locale?: string | null;
}

const CACHE_MS = 15_000;
const SPECIES = 'olli';

/**
 * Flags, message packs and app settings for the app. Read on app open and every few hours,
 * so they're cached here briefly; admin changes clear the cache in this instance and other
 * instances pick them up within CACHE_MS.
 */
@Injectable()
export class AppConfigService {
  private snapshot: Snapshot | null = null;

  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly billing: BillingService,
    private readonly ads: AdsService,
  ) {}

  invalidate() {
    this.snapshot = null;
  }

  private async load(): Promise<Snapshot> {
    if (this.snapshot && Date.now() - this.snapshot.loadedAt < CACHE_MS) return this.snapshot;
    const [flags, messages, config, experiments] = await Promise.all([
      this.db.query<{ key: string; enabled: boolean; rollout_pct: number; rules: FlagRules }>(
        'SELECT key, enabled, rollout_pct, rules FROM feature_flags ORDER BY key',
      ),
      this.db.query<MessageRow>(
        'SELECT mood, locale, kind, text, weight FROM message_packs WHERE active AND species = $1 AND weight > 0 ORDER BY id',
        [SPECIES],
      ),
      this.db.query<{ doc: AppConfigDoc }>(
        'SELECT doc FROM app_config_versions WHERE published_at IS NOT NULL ORDER BY published_at DESC, id DESC LIMIT 1',
      ),
      this.db.query<{ key: string; variants: Variant[] }>('SELECT key, variants FROM experiments WHERE active ORDER BY key'),
    ]);
    this.snapshot = {
      flags: flags.rows.map((f) => ({ key: f.key, enabled: f.enabled, rolloutPct: f.rollout_pct, rules: f.rules ?? {} })),
      messages: messages.rows,
      config: config.rows[0]?.doc ?? DEFAULT_CONFIG,
      experiments: experiments.rows,
      loadedAt: Date.now(),
    };
    return this.snapshot;
  }

  /** The config for one user, plus an ETag that changes whenever any of it does. */
  async configFor(ctx: ClientContext): Promise<{ body: ClientConfig; etag: string }> {
    const s = await this.load();
    const flags = Object.fromEntries(s.flags.map((f) => [f.key, isOn(f, ctx)]));
    const [experiments, premium] = await Promise.all([this.assign(ctx.userId, s.experiments), this.billing.entitlement(ctx.userId)]);
    const ads = await this.ads.forUser(ctx.userId, ctx.country ?? null, premium.premium);
    const body: ClientConfig = { flags, experiments, premium, ads, config: s.config, messages: this.messagesFor(s.messages, ctx.locale) };
    const etag = `"${createHash('sha256').update(JSON.stringify(body)).digest('base64url').slice(0, 27)}"`;
    return { body, etag };
  }

  /**
   * The user's variant in each running experiment. Once assigned it never changes, even if
   * the weights are edited later; new assignments are recorded so results can be counted.
   */
  private async assign(userId: string, running: { key: string; variants: Variant[] }[]): Promise<Record<string, string>> {
    if (running.length === 0) return {};
    const { rows } = await this.db.query<{ experiment_key: string; variant: string }>(
      'SELECT experiment_key, variant FROM experiment_assignments WHERE user_id = $1',
      [userId],
    );
    const known = new Map(rows.map((r) => [r.experiment_key, r.variant]));
    const result: Record<string, string> = {};
    const fresh: [string, string][] = [];
    for (const e of running) {
      const variant = known.get(e.key) ?? pickVariant(e.key, userId, e.variants);
      if (!known.has(e.key)) fresh.push([e.key, variant]);
      result[e.key] = variant;
    }
    if (fresh.length) {
      await this.db.query(
        `INSERT INTO experiment_assignments (experiment_key, user_id, variant)
         SELECT k, $1, v FROM unnest($2::text[], $3::text[]) AS t(k, v) ON CONFLICT DO NOTHING`,
        [userId, fresh.map((f) => f[0]), fresh.map((f) => f[1])],
      );
    }
    return result;
  }

  /** Lines in the user's language where there are any for that mood, English otherwise. */
  private messagesFor(rows: MessageRow[], locale?: string | null): ClientConfig['messages'] {
    const lang = (locale ?? 'en').toLowerCase().split(/[-_]/)[0];
    const pick = (kind: string, mood: string): Line[] => {
      const all = rows.filter((r) => r.kind === kind && r.mood === mood);
      const mine = all.filter((r) => r.locale === lang);
      return (mine.length ? mine : all.filter((r) => r.locale === 'en')).map((r) => ({ text: r.text, weight: r.weight }));
    };
    const byMood = (kind: string) => {
      const moods = [...new Set(rows.filter((r) => r.kind === kind && !isSassy(kind)).map((r) => r.mood))];
      return Object.fromEntries(moods.map((m) => [m, pick(kind, m)]).filter(([, lines]) => lines.length));
    };
    return {
      reminder: byMood('reminder'),
      sassy: pick('sassy', 'ANY'),
      bubble: byMood('bubble'),
      sassyBubble: pick('sassy_bubble', 'ANY'),
    };
  }

  /**
   * Records the app open (at most one write per user per hour, so app opens stay cheap) and returns
   * where the user lives: the country they picked in the app, else their time zone's country, else
   * the one the phone reports. Old app versions report the language setting's country, which is
   * "US" on many phones far from the US; a time zone can't be fooled that way.
   */
  async touchUser(ctx: ClientContext): Promise<string | null> {
    const { rows } = await this.db.query<{ country: string | null }>(
      `WITH me AS (
         SELECT u.id, CASE WHEN u.country_source = 'USER' THEN u.country ELSE COALESCE(t.country, $3, u.country) END AS country
         FROM users u LEFT JOIN time_zone_countries t ON t.tz = u.tz
         WHERE u.id = $1
       ), touched AS (
         UPDATE users u SET last_seen_at = now(), app_version = COALESCE($2, u.app_version), country = me.country
         FROM me
         WHERE u.id = me.id
           AND (u.last_seen_at IS NULL OR u.last_seen_at < now() - interval '1 hour'
                OR u.app_version IS DISTINCT FROM COALESCE($2, u.app_version)
                OR u.country IS DISTINCT FROM me.country)
       )
       SELECT country FROM me`,
      [ctx.userId, ctx.appVersion ?? null, ctx.country ?? null],
    );
    return rows[0]?.country ?? ctx.country ?? null;
  }
}
