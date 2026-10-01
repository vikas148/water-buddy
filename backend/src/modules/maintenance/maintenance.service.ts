import { Inject, Injectable, Logger } from '@nestjs/common';
import { Pool, PoolClient } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';

/** Phones that haven't checked in for this long are forgotten (FCM drops tokens after 270 days too). */
const STALE_DEVICE_DAYS = 270;
/** Notification history kept for campaign stats and the weekly limit. */
const SENDS_KEPT_DAYS = 400;
/** Monthly water-log partitions made ahead of time. */
const MONTHS_AHEAD = 2;

/**
 * Daily housekeeping (Cloud Scheduler calls POST /v1/maintenance/run): one table per month for
 * drink logs, so the biggest table stays fast as it grows, and old rows nobody needs any more.
 */
@Injectable()
export class MaintenanceService {
  private readonly log = new Logger(MaintenanceService.name);

  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  async run() {
    const partitions = await this.ensurePartitions();
    const devices = await this.db.query(`DELETE FROM devices WHERE last_seen_at < now() - make_interval(days => $1)`, [STALE_DEVICE_DAYS]);
    const sends = await this.db.query(`DELETE FROM notification_sends WHERE sent_at < now() - make_interval(days => $1)`, [SENDS_KEPT_DAYS]);
    const stats = await this.db.query("DELETE FROM api_stats WHERE hour < now() - interval '90 days'");
    const logs = await this.db.query("DELETE FROM server_logs WHERE at < now() - interval '30 days'");
    return {
      partitionsCreated: partitions,
      staleDevices: devices.rowCount ?? 0,
      oldNotifications: sends.rowCount ?? 0,
      oldTrafficRows: stats.rowCount ?? 0,
      oldServerLogs: logs.rowCount ?? 0,
    };
  }

  /**
   * A partition for this month and the next ones, and for any past month whose rows still sit in the
   * catch-all default partition (they're moved over). Returns the names created.
   */
  async ensurePartitions(): Promise<string[]> {
    const { rows } = await this.db.query<{ month: string }>(
      `SELECT to_char(m, 'YYYY-MM-DD') AS month FROM (
         SELECT generate_series(date_trunc('month', now()), date_trunc('month', now()) + make_interval(months => $1), interval '1 month') AS m
         UNION SELECT DISTINCT date_trunc('month', logged_at) FROM drink_logs_default
       ) months ORDER BY 1`,
      [MONTHS_AHEAD],
    );
    const created: string[] = [];
    for (const { month } of rows) {
      const name = `drink_logs_${month.slice(0, 4)}_${month.slice(5, 7)}`;
      const exists = await this.db.query('SELECT 1 FROM pg_class WHERE relname = $1', [name]);
      if (exists.rows[0]) continue;
      const client = await this.db.connect();
      try {
        await client.query('BEGIN');
        await this.createPartition(client, name, month);
        await client.query('COMMIT');
        created.push(name);
      } catch (e) {
        await client.query('ROLLBACK');
        this.log.error(`Couldn't create ${name}: ${e instanceof Error ? e.message : e}`);
      } finally {
        client.release();
      }
    }
    return created;
  }

  /** The default partition is detached while its rows for [month] move to the new partition. */
  private async createPartition(client: PoolClient, name: string, month: string) {
    const from = `'${month}'::timestamptz`;
    const to = `('${month}'::timestamptz + interval '1 month')`;
    await client.query('LOCK TABLE drink_logs IN ACCESS EXCLUSIVE MODE');
    await client.query('ALTER TABLE drink_logs DETACH PARTITION drink_logs_default');
    await client.query(`CREATE TABLE ${name} PARTITION OF drink_logs FOR VALUES FROM (${from}) TO (${to})`);
    await client.query(`INSERT INTO drink_logs SELECT * FROM drink_logs_default WHERE logged_at >= ${from} AND logged_at < ${to}`);
    await client.query(`DELETE FROM drink_logs_default WHERE logged_at >= ${from} AND logged_at < ${to}`);
    await client.query('ALTER TABLE drink_logs ATTACH PARTITION drink_logs_default DEFAULT');
  }
}
