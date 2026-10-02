import { BeforeApplicationShutdown, Global, Inject, Injectable, Module } from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';

export type LogLevel = 'error' | 'warn' | 'info';

/** What the exception filter leaves on the request for the request log. */
export interface RequestError {
  message: string;
  detail?: string;
}

/** The parts of an Express request and response the request log reads. */
export interface LoggedRequest {
  method: string;
  originalUrl: string;
  baseUrl?: string;
  route?: { path?: string };
  headers: Record<string, string | string[] | undefined>;
  user?: { id?: string };
  /** Set by the auth guard even when it then refuses the request (a suspended account). */
  logUserId?: string;
  /** The user's "detailed logging" end time, set by the auth guard. */
  debugUntil?: Date | null;
  logError?: RequestError;
}

interface Stat {
  hour: string;
  method: string;
  route: string;
  requests: number;
  err4xx: number;
  err5xx: number;
  totalMs: number;
  maxMs: number;
  slow: number;
}

const FLUSH_MS = 60_000;
const CLEANUP_MS = 3_600_000;
const SLOW_MS = 1_000;
const MAX = { path: 300, message: 1_000, detail: 4_000 };

const cut = (s: string | undefined | null, n: number) => (s == null ? null : s.length > n ? `${s.slice(0, n - 1)}…` : s);

/**
 * Server logs for support and debugging, kept in Postgres so the admin panel can show them:
 * failed requests (4xx and 5xx), warnings and errors the server logs, and every request from a
 * user with detailed logging on. Never request bodies or query strings (they can hold tokens).
 * Traffic per route is counted in memory and written once a minute.
 */
@Injectable()
export class ServerLogService implements BeforeApplicationShutdown {
  private stats = new Map<string, Stat>();
  private pending = new Set<Promise<unknown>>();
  private lastFlush = Date.now();
  private lastCleanup = 0;
  private flushing: Promise<void> | null = null;

  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  /** Called when a response has been sent. */
  onRequest(req: LoggedRequest, status: number, ms: number) {
    if (req.method === 'OPTIONS') return;
    const route = req.route?.path ? `${req.baseUrl ?? ''}${req.route.path}` : null;
    if (route === '/health' || route === '/healthz') return;
    this.count(req.method, route ?? '(no route)', status, ms);

    // Unknown URLs are mostly bots; they only show up in the counts.
    if (route) {
      const userId = req.user?.id ?? req.logUserId ?? null;
      const debug = !!req.debugUntil && new Date(req.debugUntil).getTime() > Date.now();
      const level: LogLevel | null = status >= 500 ? 'error' : status >= 400 ? 'warn' : debug ? 'info' : null;
      if (level) {
        const version = Number(req.headers['x-app-version']);
        this.write({
          level,
          source: 'request',
          userId,
          method: req.method,
          route,
          path: req.originalUrl.split('?')[0],
          status,
          ms: Math.round(ms),
          appVersion: Number.isInteger(version) && version > 0 ? version : null,
          message: req.logError?.message ?? null,
          detail: status >= 500 ? (req.logError?.detail ?? null) : null,
        });
      }
    }
    if (Date.now() - this.lastFlush > FLUSH_MS) void this.flush();
  }

  /** A warning or error from somewhere in the server (through the Nest logger). */
  log(level: LogLevel, source: string, message: string, detail?: string) {
    this.write({ level, source, message, detail: detail ?? null });
  }

  /** Writes the counts and waits for log rows still being saved. The admin panel calls it before reading. */
  async flush() {
    if (this.flushing) return this.flushing;
    this.flushing = this.doFlush().finally(() => (this.flushing = null));
    return this.flushing;
  }

  /** Before the database pool closes (that happens in onApplicationShutdown). */
  async beforeApplicationShutdown() {
    await this.flush();
  }

  private count(method: string, route: string, status: number, ms: number) {
    const hour = new Date(Math.floor(Date.now() / 3_600_000) * 3_600_000).toISOString();
    const key = `${hour} ${method} ${route}`;
    let s = this.stats.get(key);
    if (!s) {
      s = { hour, method, route, requests: 0, err4xx: 0, err5xx: 0, totalMs: 0, maxMs: 0, slow: 0 };
      this.stats.set(key, s);
    }
    s.requests++;
    if (status >= 500) s.err5xx++;
    else if (status >= 400) s.err4xx++;
    s.totalMs += Math.round(ms);
    s.maxMs = Math.max(s.maxMs, Math.round(ms));
    if (ms > SLOW_MS) s.slow++;
  }

  private write(e: {
    level: LogLevel;
    source: string;
    userId?: string | null;
    method?: string;
    route?: string;
    path?: string;
    status?: number;
    ms?: number;
    appVersion?: number | null;
    message: string | null;
    detail: string | null;
  }) {
    const p = this.db
      .query(
        `INSERT INTO server_logs (level, source, user_id, method, route, path, status, ms, app_version, message, detail)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11)`,
        [
          e.level,
          e.source,
          e.userId ?? null,
          e.method ?? null,
          e.route ?? null,
          cut(e.path, MAX.path),
          e.status ?? null,
          e.ms ?? null,
          e.appVersion ?? null,
          cut(e.message, MAX.message),
          cut(e.detail, MAX.detail),
        ],
      )
      // Not through the Nest logger: a failing database would log about itself forever.
      .catch((err) => console.error(`Could not save a server log: ${err}`))
      .finally(() => this.pending.delete(p));
    this.pending.add(p);
  }

  private async doFlush() {
    this.lastFlush = Date.now();
    const batch = [...this.stats.values()];
    this.stats.clear();
    for (const s of batch) {
      await this.db
        .query(
          `INSERT INTO api_stats (hour, method, route, requests, err_4xx, err_5xx, total_ms, max_ms, slow)
           VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9)
           ON CONFLICT (hour, method, route) DO UPDATE SET
             requests = api_stats.requests + EXCLUDED.requests, err_4xx = api_stats.err_4xx + EXCLUDED.err_4xx,
             err_5xx = api_stats.err_5xx + EXCLUDED.err_5xx, total_ms = api_stats.total_ms + EXCLUDED.total_ms,
             max_ms = GREATEST(api_stats.max_ms, EXCLUDED.max_ms), slow = api_stats.slow + EXCLUDED.slow`,
          [s.hour, s.method, s.route, s.requests, s.err4xx, s.err5xx, s.totalMs, s.maxMs, s.slow],
        )
        .catch((err) => console.error(`Could not save request counts: ${err}`));
    }
    await Promise.all([...this.pending]);
    if (Date.now() - this.lastCleanup > CLEANUP_MS) {
      this.lastCleanup = Date.now();
      await this.db.query("DELETE FROM server_logs WHERE at < now() - interval '30 days'").catch(() => undefined);
      await this.db.query("DELETE FROM api_stats WHERE hour < now() - interval '90 days'").catch(() => undefined);
    }
  }
}

@Global()
@Module({ providers: [ServerLogService], exports: [ServerLogService] })
export class ServerLogsModule {}
