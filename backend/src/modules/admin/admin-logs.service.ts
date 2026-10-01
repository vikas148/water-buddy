import { Inject, Injectable } from '@nestjs/common';
import { Pool } from 'pg';
import { ServerLogService } from '../../common/server-logs/server-logs.service';
import { PG_POOL } from '../../infra/database/database.module';

export interface LogQuery {
  level?: string;
  q?: string;
  userId?: string;
  source?: string;
  before?: string;
  limit?: number;
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Server logs and traffic for the admin panel (Server logs page, and each user's page). */
@Injectable()
export class AdminLogsService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly logs: ServerLogService,
  ) {}

  /** Newest first; page with `before` (the last id you got). */
  async list(f: LogQuery) {
    await this.logs.flush();
    const levels = (f.level ?? '').split(',').filter((l) => ['error', 'warn', 'info'].includes(l));
    const limit = Math.min(Math.max(Number(f.limit) || 100, 1), 200);
    const { rows } = await this.db.query(
      `SELECT id, at, level, source, user_id, method, route, path, status, ms, app_version, message, detail
       FROM server_logs
       WHERE ($1::text[] IS NULL OR level = ANY($1))
         AND ($2::text IS NULL OR route ILIKE '%' || $2 || '%' OR path ILIKE '%' || $2 || '%' OR message ILIKE '%' || $2 || '%' OR source ILIKE '%' || $2 || '%')
         AND ($3::uuid IS NULL OR user_id = $3)
         AND ($4::text IS NULL OR source = $4)
         AND ($5::bigint IS NULL OR id < $5)
       ORDER BY id DESC LIMIT $6`,
      [
        levels.length ? levels : null,
        f.q?.trim() || null,
        f.userId && UUID.test(f.userId) ? f.userId : null,
        f.source?.trim() || null,
        f.before && /^\d+$/.test(f.before) ? f.before : null,
        limit,
      ],
    );
    return rows.map(toEntry);
  }

  /** Traffic, error rates and slow routes over the last [hours]. */
  async summary(hoursWanted = 24) {
    await this.logs.flush();
    const hours = Math.min(Math.max(Math.trunc(hoursWanted) || 24, 1), 24 * 14);
    const [totals, hourly, routes, sources] = await Promise.all([
      this.db.query(
        `SELECT COALESCE(sum(requests), 0)::int AS requests, COALESCE(sum(err_4xx), 0)::int AS err_4xx,
                COALESCE(sum(err_5xx), 0)::int AS err_5xx, COALESCE(sum(slow), 0)::int AS slow,
                COALESCE(sum(total_ms), 0)::bigint AS total_ms
         FROM api_stats WHERE hour > now() - make_interval(hours => $1)`,
        [hours],
      ),
      this.db.query(
        `SELECT to_char(h, 'YYYY-MM-DD"T"HH24:00') AS hour,
                COALESCE(sum(s.requests), 0)::int AS requests, COALESCE(sum(s.err_4xx), 0)::int AS err_4xx, COALESCE(sum(s.err_5xx), 0)::int AS err_5xx
         FROM generate_series(date_trunc('hour', now()) - make_interval(hours => $1 - 1), date_trunc('hour', now()), interval '1 hour') h
         LEFT JOIN api_stats s ON s.hour = h
         GROUP BY h ORDER BY h`,
        [hours],
      ),
      this.db.query(
        `SELECT method, route, sum(requests)::int AS requests, sum(err_4xx)::int AS err_4xx, sum(err_5xx)::int AS err_5xx,
                round(sum(total_ms)::numeric / NULLIF(sum(requests), 0))::int AS avg_ms, max(max_ms)::int AS max_ms, sum(slow)::int AS slow
         FROM api_stats WHERE hour > now() - make_interval(hours => $1)
         GROUP BY 1, 2 ORDER BY sum(err_5xx) DESC, sum(requests) DESC LIMIT 40`,
        [hours],
      ),
      // Warnings and errors the server logged outside requests (Google Play checks, push sends...).
      this.db.query(
        `SELECT source, level, count(*)::int AS n, max(at) AS last_at FROM server_logs
         WHERE source <> 'request' AND at > now() - make_interval(hours => $1) GROUP BY 1, 2 ORDER BY n DESC LIMIT 20`,
        [hours],
      ),
    ]);
    const t = totals.rows[0];
    return {
      hours,
      requests: t.requests,
      err4xx: t.err_4xx,
      err5xx: t.err_5xx,
      slow: t.slow,
      avgMs: t.requests ? Math.round(Number(t.total_ms) / t.requests) : null,
      errorRate: t.requests ? Math.round((t.err_5xx / t.requests) * 10_000) / 100 : null,
      hourly: hourly.rows.map((h) => ({ hour: h.hour, requests: h.requests, err4xx: h.err_4xx, err5xx: h.err_5xx })),
      routes: routes.rows.map((r) => ({ method: r.method, route: r.route, requests: r.requests, err4xx: r.err_4xx, err5xx: r.err_5xx, avgMs: r.avg_ms, maxMs: r.max_ms, slow: r.slow })),
      sources: sources.rows.map((s) => ({ source: s.source, level: s.level, count: s.n, lastAt: s.last_at })),
    };
  }
}

export function toEntry(r: Record<string, unknown>) {
  return {
    id: String(r.id),
    at: r.at,
    level: r.level,
    source: r.source,
    userId: r.user_id,
    method: r.method,
    route: r.route,
    path: r.path,
    status: r.status,
    ms: r.ms,
    appVersion: r.app_version,
    message: r.message,
    detail: r.detail,
  };
}
