import { Inject, Injectable } from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';
import type { LogDto } from './logs.controller';
import { ProgressService } from './progress.service';

export const MAX_BATCH = 500;
const MAX_AGE_MS = 90 * 24 * 60 * 60 * 1000; // older logs can't affect anything the app shows
const MAX_CLOCK_SKEW_MS = 24 * 60 * 60 * 1000;

export interface BatchResult {
  /** Stored (or already stored); the client can mark these synced. */
  accepted: string[];
  /** Will never be accepted (bad timestamp, or the id belongs to someone else); the client should drop these too. */
  rejected: string[];
}

@Injectable()
export class LogsService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly progress: ProgressService,
  ) {}

  /**
   * The user's drinks, newest first, for a new phone signing in to this account. Page with
   * [before] (the loggedAt of the last one you got).
   */
  async list(userId: string, before: string | undefined, limit: number) {
    const at = before && !Number.isNaN(Date.parse(before)) ? new Date(before) : null;
    const { rows } = await this.db.query(
      `SELECT id, amount_ml, logged_at, source FROM drink_logs
       WHERE user_id = $1 AND deleted_at IS NULL AND ($2::timestamptz IS NULL OR logged_at < $2)
       ORDER BY logged_at DESC LIMIT $3`,
      [userId, at, limit],
    );
    const logs = rows.map((r) => ({ id: r.id, amountMl: r.amount_ml, loggedAt: new Date(r.logged_at).toISOString(), source: r.source }));
    return { logs, nextBefore: rows.length === limit ? logs[logs.length - 1].loggedAt : null };
  }

  /**
   * Idempotent upsert keyed by the client UUID, so retries and duplicate syncs are harmless.
   * One statement per batch keeps a sync to a single round trip.
   */
  async batchUpsert(userId: string, logs: LogDto[], now = Date.now()): Promise<BatchResult> {
    const rejected: string[] = [];
    // Last write wins within a batch; Postgres can't update the same row twice in one statement.
    const unique = [...new Map(logs.map((log) => [log.id, log])).values()];
    const valid = unique.filter((log) => {
      const at = Date.parse(log.loggedAt);
      const ok = at <= now + MAX_CLOCK_SKEW_MS && at >= now - MAX_AGE_MS;
      if (!ok) rejected.push(log.id);
      return ok;
    });
    if (valid.length === 0) return { accepted: [], rejected };

    // ON CONFLICT only updates rows owned by this user; a colliding id from another
    // user is left untouched and simply doesn't come back in RETURNING.
    const { rows } = await this.db.query<{ id: string }>(
      `INSERT INTO drink_logs (id, user_id, amount_ml, logged_at, source, deleted_at)
       SELECT l.id, $1, l.amount_ml, l.logged_at, l.source, CASE WHEN l.deleted THEN now() END
       FROM unnest($2::uuid[], $3::int[], $4::timestamptz[], $5::text[], $6::bool[])
         AS l(id, amount_ml, logged_at, source, deleted)
       ON CONFLICT (id, logged_at) DO UPDATE
         SET amount_ml = EXCLUDED.amount_ml,
             deleted_at = CASE WHEN EXCLUDED.deleted_at IS NULL THEN NULL
                               ELSE COALESCE(drink_logs.deleted_at, EXCLUDED.deleted_at) END,
             updated_at = now()
         WHERE drink_logs.user_id = EXCLUDED.user_id
       RETURNING id`,
      [
        userId,
        valid.map((l) => l.id),
        valid.map((l) => l.amountMl),
        valid.map((l) => l.loggedAt),
        valid.map((l) => l.source),
        valid.map((l) => l.deleted ?? false),
      ],
    );

    const stored = new Set(rows.map((r) => r.id));
    for (const log of valid) if (!stored.has(log.id)) rejected.push(log.id);
    // Friends' progress, streaks and Droplets read the daily totals.
    await this.progress.refreshDays(userId, valid.filter((l) => stored.has(l.id)).map((l) => l.loggedAt));
    return { accepted: [...stored], rejected };
  }
}
