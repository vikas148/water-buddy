import { Inject, Injectable } from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';

export interface DayPoint {
  day: string;
  activeUsers: number;
  newUsers: number;
  logs: number;
  ml: number;
}

const pct = (kept: number, cohort: number) => (cohort ? Math.round((kept / cohort) * 1000) / 10 : null);

/**
 * Dashboard basics straight from Postgres (UTC days). "Active" means logged water that day.
 * Crash-free rate and revenue come later from Crashlytics and Play via BigQuery.
 */
@Injectable()
export class DashboardService {
  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  async summary() {
    const [headline, activity, signups, retention] = await Promise.all([
      this.db.query(
        `SELECT
           (SELECT count(*) FROM users)::int AS total_users,
           (SELECT count(*) FROM users WHERE created_at >= now() - interval '7 days')::int AS new_users_7d,
           (SELECT count(*) FROM users WHERE last_seen_at >= now() - interval '24 hours')::int AS opened_24h,
           (SELECT count(*) FROM users WHERE status = 'suspended')::int AS suspended,
           (SELECT count(DISTINCT user_id) FROM drink_logs WHERE deleted_at IS NULL AND logged_at >= now() - interval '7 days')::int AS active_7d,
           (SELECT count(DISTINCT user_id) FROM drink_logs WHERE deleted_at IS NULL AND logged_at >= now() - interval '30 days')::int AS active_30d,
           (SELECT count(*) FROM feature_flags WHERE enabled)::int AS flags_on,
           (SELECT count(*) FROM feature_flags)::int AS flags_total`,
      ),
      this.db.query(
        `SELECT to_char((logged_at AT TIME ZONE 'UTC')::date, 'YYYY-MM-DD') AS day,
                count(DISTINCT user_id)::int AS active, count(*)::int AS logs, sum(amount_ml)::bigint AS ml
         FROM drink_logs
         WHERE deleted_at IS NULL AND logged_at >= (now() AT TIME ZONE 'UTC')::date - 29
         GROUP BY 1`,
      ),
      this.db.query(
        `SELECT to_char((created_at AT TIME ZONE 'UTC')::date, 'YYYY-MM-DD') AS day, count(*)::int AS n
         FROM users WHERE created_at >= (now() AT TIME ZONE 'UTC')::date - 29 GROUP BY 1`,
      ),
      // Of the users who joined in the last ~30 days, how many logged water 1 and 7 days later.
      this.db.query(
        `WITH today AS (SELECT (now() AT TIME ZONE 'UTC')::date AS d),
         cohort AS (
           SELECT u.id, (u.created_at AT TIME ZONE 'UTC')::date AS d0 FROM users u, today
           WHERE (u.created_at AT TIME ZONE 'UTC')::date BETWEEN today.d - 37 AND today.d - 2
         ),
         kept AS (
           SELECT c.id, c.d0,
             EXISTS (SELECT 1 FROM drink_logs l WHERE l.user_id = c.id AND l.deleted_at IS NULL
                     AND (l.logged_at AT TIME ZONE 'UTC')::date = c.d0 + 1) AS d1,
             EXISTS (SELECT 1 FROM drink_logs l WHERE l.user_id = c.id AND l.deleted_at IS NULL
                     AND (l.logged_at AT TIME ZONE 'UTC')::date = c.d0 + 7) AS d7
           FROM cohort c
         )
         SELECT
           count(*) FILTER (WHERE d0 >= today.d - 31)::int AS d1_cohort,
           count(*) FILTER (WHERE d0 >= today.d - 31 AND d1)::int AS d1_kept,
           count(*) FILTER (WHERE d0 <= today.d - 8)::int AS d7_cohort,
           count(*) FILTER (WHERE d0 <= today.d - 8 AND d7)::int AS d7_kept
         FROM kept, today`,
      ),
    ]);

    const byDay = new Map<string, DayPoint>();
    const today = new Date();
    for (let back = 29; back >= 0; back--) {
      const d = new Date(Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), today.getUTCDate() - back)).toISOString().slice(0, 10);
      byDay.set(d, { day: d, activeUsers: 0, newUsers: 0, logs: 0, ml: 0 });
    }
    for (const r of activity.rows) {
      const p = byDay.get(r.day);
      if (p) Object.assign(p, { activeUsers: r.active, logs: r.logs, ml: Number(r.ml) });
    }
    for (const r of signups.rows) {
      const p = byDay.get(r.day);
      if (p) p.newUsers = r.n;
    }
    const series = [...byDay.values()];
    const h = headline.rows[0];
    const t = series[series.length - 1];
    const r = retention.rows[0];
    return {
      totalUsers: h.total_users,
      newUsers7d: h.new_users_7d,
      openedApp24h: h.opened_24h,
      activeToday: t.activeUsers,
      active7d: h.active_7d,
      active30d: h.active_30d,
      suspended: h.suspended,
      averageMlToday: t.activeUsers ? Math.round(t.ml / t.activeUsers) : 0,
      retention: {
        d1: pct(r.d1_kept, r.d1_cohort),
        d1Cohort: r.d1_cohort,
        d7: pct(r.d7_kept, r.d7_cohort),
        d7Cohort: r.d7_cohort,
      },
      flags: { on: h.flags_on, total: h.flags_total },
      series,
    };
  }
}
