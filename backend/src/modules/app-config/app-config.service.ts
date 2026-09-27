import { Inject, Injectable } from '@nestjs/common';
import { createHash } from 'node:crypto';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';
import { AppConfigDoc, DEFAULT_CONFIG } from './config-doc';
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
  loadedAt: number;
}

export interface Line {
  text: string;
  weight: number;
}

/** What GET /v1/config returns; the Android app caches it and falls back to built-in values. */
export interface ClientConfig {
  flags: Record<string, boolean>;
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

  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  invalidate() {
    this.snapshot = null;
  }

  private async load(): Promise<Snapshot> {
    if (this.snapshot && Date.now() - this.snapshot.loadedAt < CACHE_MS) return this.snapshot;
    const [flags, messages, config] = await Promise.all([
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
    ]);
    this.snapshot = {
      flags: flags.rows.map((f) => ({ key: f.key, enabled: f.enabled, rolloutPct: f.rollout_pct, rules: f.rules ?? {} })),
      messages: messages.rows,
      config: config.rows[0]?.doc ?? DEFAULT_CONFIG,
      loadedAt: Date.now(),
    };
    return this.snapshot;
  }

  /** The config for one user, plus an ETag that changes whenever any of it does. */
  async configFor(ctx: ClientContext): Promise<{ body: ClientConfig; etag: string }> {
    const s = await this.load();
    const flags = Object.fromEntries(s.flags.map((f) => [f.key, isOn(f, ctx)]));
    const body: ClientConfig = { flags, config: s.config, messages: this.messagesFor(s.messages, ctx.locale) };
    const etag = `"${createHash('sha256').update(JSON.stringify(body)).digest('base64url').slice(0, 27)}"`;
    return { body, etag };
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

  /** At most one write per user per hour, so app opens stay cheap. */
  async touchUser(ctx: ClientContext) {
    await this.db.query(
      `UPDATE users SET last_seen_at = now(),
         app_version = COALESCE($2, app_version),
         country = COALESCE($3, country)
       WHERE id = $1
         AND (last_seen_at IS NULL OR last_seen_at < now() - interval '1 hour'
              OR app_version IS DISTINCT FROM COALESCE($2, app_version)
              OR country IS DISTINCT FROM COALESCE($3, country))`,
      [ctx.userId, ctx.appVersion ?? null, ctx.country ?? null],
    );
  }
}
