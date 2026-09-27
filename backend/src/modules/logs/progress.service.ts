import { Inject, Injectable } from '@nestjs/common';
import { Pool, PoolClient } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';

/**
 * Droplets, the collection currency: one per glass (250 ml) up to 12 a day, plus a bonus
 * for reaching the daily goal. Mirrored in the app (core/mood Droplets.kt) for display only;
 * the server's number is the one that can be spent.
 */
export const DROPLETS = { mlPerDroplet: 250, maxPerDay: 12, goalBonus: 5 };

/**
 * A drink at 1 AM still belongs to the day you were awake in. The app uses the user's own
 * wake time for this; the server uses a fixed 4 AM cut-off, which agrees for nearly everyone.
 */
const DAY_SQL = (col: string, tz: string) => `((${col} AT TIME ZONE ${tz}) - interval '4 hours')::date`;

const DEFAULT_GOAL_ML = 2000;

type Db = Pool | PoolClient;

/** Daily totals (recomputed as logs sync), streaks and Droplet balances. */
@Injectable()
export class ProgressService {
  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  /** Recomputes the days these drink times fall on, in the user's time zone. */
  async refreshDays(userId: string, loggedAt: string[], db: Db = this.db) {
    if (loggedAt.length === 0) return;
    await db.query(
      `WITH u AS (SELECT tz, COALESCE(goal_ml, ${DEFAULT_GOAL_ML}) AS goal FROM users WHERE id = $1),
       days AS (SELECT DISTINCT ${DAY_SQL('t', 'u.tz')} AS day FROM unnest($2::timestamptz[]) AS t, u)
       INSERT INTO daily_totals (user_id, day, total_ml, goal_ml, met)
       SELECT $1, days.day, COALESCE(s.ml, 0), u.goal, COALESCE(s.ml, 0) >= u.goal
       FROM days CROSS JOIN u
       LEFT JOIN LATERAL (
         SELECT sum(l.amount_ml)::int AS ml FROM drink_logs l
         WHERE l.user_id = $1 AND l.deleted_at IS NULL
           -- A wide time range first, so the (user_id, logged_at) index does the work.
           AND l.logged_at >= days.day::timestamp - interval '1 day' AND l.logged_at < days.day::timestamp + interval '3 days'
           AND ${DAY_SQL('l.logged_at', 'u.tz')} = days.day
       ) s ON true
       ON CONFLICT (user_id, day) DO UPDATE
         SET total_ml = EXCLUDED.total_ml, goal_ml = EXCLUDED.goal_ml, met = EXCLUDED.met`,
      [userId, loggedAt],
    );
  }

  /** Today's water for these users, each in their own time zone. */
  async today(userIds: string[]): Promise<Map<string, { ml: number; goalMl: number }>> {
    if (userIds.length === 0) return new Map();
    const { rows } = await this.db.query(
      `SELECT u.id, COALESCE(d.total_ml, 0) AS ml, COALESCE(d.goal_ml, u.goal_ml, ${DEFAULT_GOAL_ML}) AS goal
       FROM users u
       LEFT JOIN daily_totals d ON d.user_id = u.id AND d.day = ${DAY_SQL('now()', 'u.tz')}
       WHERE u.id = ANY($1::uuid[])`,
      [userIds],
    );
    return new Map(rows.map((r) => [r.id, { ml: r.ml, goalMl: r.goal }]));
  }

  /**
   * Consecutive days with the goal met, ending today or yesterday (today may still be in
   * progress), and the best run ever.
   */
  async streaks(userId: string): Promise<{ current: number; best: number }> {
    const { rows } = await this.db.query<{ day: string; met: boolean; today: string }>(
      `SELECT to_char(d.day, 'YYYY-MM-DD') AS day, d.met, to_char(${DAY_SQL('now()', 'u.tz')}, 'YYYY-MM-DD') AS today
       FROM daily_totals d JOIN users u ON u.id = d.user_id
       WHERE d.user_id = $1 AND d.met ORDER BY d.day`,
      [userId],
    );
    let best = 0;
    let run = 0;
    let prev: number | null = null;
    for (const r of rows) {
      const n = Date.parse(r.day) / 86_400_000;
      run = prev !== null && n === prev + 1 ? run + 1 : 1;
      best = Math.max(best, run);
      prev = n;
    }
    const today = rows[0] ? Date.parse(rows[0].today) / 86_400_000 : null;
    const current = prev !== null && today !== null && today - prev <= 1 ? run : 0;
    return { current, best };
  }

  /** Earned from daily totals, plus grants, minus spending. */
  async balance(userId: string, db: Db = this.db): Promise<number> {
    const { rows } = await db.query(
      `SELECT
         (SELECT COALESCE(sum(LEAST(total_ml / $2, $3) + CASE WHEN met THEN $4 ELSE 0 END), 0)
            FROM daily_totals WHERE user_id = $1)::int
         + (SELECT COALESCE(sum(delta), 0) FROM wallet_txns WHERE user_id = $1)::int AS balance`,
      [userId, DROPLETS.mlPerDroplet, DROPLETS.maxPerDay, DROPLETS.goalBonus],
    );
    return rows[0].balance;
  }
}
