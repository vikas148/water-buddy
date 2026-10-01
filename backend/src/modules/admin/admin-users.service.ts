import { BadRequestException, ForbiddenException, Inject, Injectable, NotFoundException } from '@nestjs/common';
import { Pool } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';
import { AccountAdmin } from '../../infra/firebase/token-verifier';
import { ProgressService } from '../logs/progress.service';
import { UsersService } from '../users/users.service';
import { AdminBillingService } from './admin-billing.service';
import { AdminSocialService } from './admin-social.service';

export const USER_ACTIONS = [
  'suspend',
  'unsuspend',
  'force-logout',
  'delete',
  'grant-droplets',
  'clear-name',
  'grant-premium',
  'revoke-premium',
  'recheck-premium',
  'take-droplets',
  'debug-on',
  'debug-off',
] as const;
export type UserAction = (typeof USER_ACTIONS)[number];

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** "Vikas" -> "V****". Personal fields are masked unless someone reveals them with a reason. */
export function mask(value: string | null): string | null {
  if (!value) return value;
  return value[0] + '*'.repeat(Math.min(Math.max(value.length - 1, 3), 8));
}

/** Support tools: find a user, see what happened, act with a reason. Everything is audited. */
@Injectable()
export class AdminUsersService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly audit: AuditService,
    private readonly users: UsersService,
    private readonly accounts: AccountAdmin,
    private readonly progress: ProgressService,
    private readonly social: AdminSocialService,
    private readonly billing: AdminBillingService,
  ) {}

  /** By user ID, Support ID (Firebase UID), name, or a Google Play order number from a receipt (GPA.…). */
  async search(q: string | undefined, status: string | undefined) {
    const term = q?.trim() || null;
    const order = term && /^GPA\./i.test(term) ? term.toUpperCase() : null;
    const { rows } = await this.db.query(
      `SELECT u.id, u.name, u.country, u.status, u.created_at, u.last_seen_at, u.app_version,
              (SELECT count(*) FROM drink_logs d WHERE d.user_id = u.id AND d.deleted_at IS NULL)::int AS logs
       FROM users u
       WHERE ($1::text IS NULL
              OR u.id = $2::uuid
              OR u.firebase_uid = $1
              OR u.name ILIKE '%' || $1 || '%'
              -- A receipt shows the first order; renewals add "..0", "..1" to it.
              OR ($4::text IS NOT NULL AND u.id IN (
                    SELECT user_id FROM payments WHERE upper(order_id) LIKE $4 || '%'
                    UNION SELECT user_id FROM subscriptions WHERE upper(latest_order_id) LIKE $4 || '%'
                    UNION SELECT user_id FROM product_purchases WHERE upper(order_id) LIKE $4 || '%')))
         AND ($3::text IS NULL OR u.status = $3)
       ORDER BY u.created_at DESC
       LIMIT 50`,
      // The ID goes in its own parameter: casting arbitrary search text to uuid would fail.
      [term, term !== null && UUID.test(term) ? term : null, status || null, order],
    );
    return rows.map((r) => ({
      id: r.id,
      name: mask(r.name),
      country: r.country,
      status: r.status,
      createdAt: r.created_at,
      lastSeenAt: r.last_seen_at,
      appVersion: r.app_version,
      logs: r.logs,
    }));
  }

  private async row(id: string) {
    if (!UUID.test(id)) throw new NotFoundException('No such user');
    const { rows } = await this.db.query('SELECT * FROM users WHERE id = $1', [id]);
    if (!rows[0]) throw new NotFoundException('No such user');
    return rows[0];
  }

  async detail(id: string) {
    const u = await this.row(id);
    const [devices, days, totals, notes, history, droplets, streak, social, billing] = await Promise.all([
      this.db.query('SELECT app_version, os_version, last_seen_at FROM devices WHERE user_id = $1 ORDER BY last_seen_at DESC', [id]),
      this.db.query(
        `SELECT to_char((logged_at AT TIME ZONE $2)::date, 'YYYY-MM-DD') AS day, sum(amount_ml)::int AS ml, count(*)::int AS logs
         FROM drink_logs WHERE user_id = $1 AND deleted_at IS NULL AND logged_at > now() - interval '14 days'
         GROUP BY 1 ORDER BY 1`,
        [id, u.tz],
      ),
      this.db.query(
        `SELECT count(*)::int AS logs, COALESCE(sum(amount_ml), 0)::int AS ml, min(logged_at) AS first_log, max(logged_at) AS last_log
         FROM drink_logs WHERE user_id = $1 AND deleted_at IS NULL`,
        [id],
      ),
      this.db.query(
        `SELECT n.id, n.text, n.created_at, a.email AS admin FROM support_notes n JOIN admin_users a ON a.id = n.admin_id
         WHERE n.user_id = $1 ORDER BY n.created_at DESC LIMIT 50`,
        [id],
      ),
      this.db.query(
        `SELECT l.id, l.action, l.reason, l.at, a.email AS admin FROM audit_log l LEFT JOIN admin_users a ON a.id = l.admin_id
         WHERE l.target = $1 ORDER BY l.at DESC LIMIT 50`,
        [`user:${id}`],
      ),
      this.progress.balance(id),
      this.progress.streaks(id),
      this.db.query(
        `SELECT
           (SELECT count(*)::int FROM friendships WHERE (user_a = $1 OR user_b = $1) AND status = 'accepted') AS friends,
           (SELECT count(*)::int FROM nudges WHERE from_user = $1 AND created_at > now() - interval '7 days') AS nudges_sent_7d,
           (SELECT count(*)::int FROM reports WHERE reported = $1) AS reports_against,
           (SELECT count(*)::int FROM reports WHERE reported = $1 AND status = 'open') AS open_reports,
           (SELECT array_agg(p.slug ORDER BY p.sort) FROM user_pets up JOIN pets p ON p.id = up.pet_id WHERE up.user_id = $1) AS pets`,
        [id],
      ),
      this.billing.userBilling(id),
    ]);
    const s = social.rows[0];
    return {
      id: u.id,
      name: mask(u.name),
      city: mask(u.city),
      country: u.country,
      tz: u.tz,
      status: u.status,
      createdAt: u.created_at,
      lastSeenAt: u.last_seen_at,
      appVersion: u.app_version,
      goalMl: u.goal_ml,
      overlayMode: u.overlay_mode,
      debugUntil: u.debug_until && new Date(u.debug_until) > new Date() ? u.debug_until : null,
      activePet: u.active_pet,
      pets: ['olli', ...(s.pets ?? [])],
      droplets,
      streak,
      friends: s.friends,
      nudgesSent7d: s.nudges_sent_7d,
      reportsAgainst: s.reports_against,
      openReports: s.open_reports,
      billing,
      devices: devices.rows.map((d) => ({ appVersion: d.app_version, osVersion: d.os_version, lastSeenAt: d.last_seen_at })),
      last14Days: days.rows,
      totals: { logs: totals.rows[0].logs, ml: totals.rows[0].ml, firstLog: totals.rows[0].first_log, lastLog: totals.rows[0].last_log },
      notes: notes.rows.map((n) => ({ id: String(n.id), text: n.text, createdAt: n.created_at, admin: n.admin })),
      history: history.rows.map((h) => ({ id: String(h.id), action: h.action, reason: h.reason, at: h.at, admin: h.admin })),
    };
  }

  /** Shows the unmasked personal fields; the reason is logged. */
  async reveal(id: string, reason: string, admin: AdminUser) {
    const u = await this.row(id);
    await this.audit.record({ adminId: admin.id, action: 'user.reveal', target: `user:${id}`, reason });
    return { name: u.name, city: u.city, firebaseUid: u.firebase_uid };
  }

  async act(id: string, action: UserAction, reason: string, admin: AdminUser, amount?: number) {
    const u = await this.row(id);
    if (action === 'delete' && admin.role !== 'owner' && admin.role !== 'admin') {
      throw new ForbiddenException('Only owners and admins can delete accounts');
    }
    switch (action) {
      case 'suspend':
      case 'unsuspend': {
        const status = action === 'suspend' ? 'suspended' : 'active';
        if (u.status === status) throw new BadRequestException(`The account is already ${status}`);
        await this.db.query('UPDATE users SET status = $2 WHERE id = $1', [id, status]);
        await this.audit.record({ adminId: admin.id, action: `user.${action}`, target: `user:${id}`, reason, before: { status: u.status }, after: { status } });
        break;
      }
      case 'force-logout':
        await this.accounts.revokeSessions(u.firebase_uid);
        await this.audit.record({ adminId: admin.id, action: 'user.force-logout', target: `user:${id}`, reason });
        break;
      case 'grant-droplets':
        await this.social.grantDroplets(id, amount ?? 0, reason, admin);
        break;
      case 'clear-name':
        await this.social.clearName(id, reason, admin);
        break;
      case 'grant-premium':
        await this.billing.grantPremium(id, amount ?? 0, reason, admin);
        break;
      case 'revoke-premium':
        await this.billing.revokePremium(id, reason, admin);
        break;
      case 'recheck-premium':
        await this.billing.recheck(id, reason, admin);
        break;
      case 'take-droplets':
        await this.takeDroplets(id, amount ?? 0, reason, admin);
        break;
      case 'debug-on': {
        const hours = amount ?? 24;
        if (!Number.isInteger(hours) || hours < 1 || hours > 72) throw new BadRequestException('Hours: 1 to 72');
        const { rows } = await this.db.query('UPDATE users SET debug_until = now() + make_interval(hours => $2) WHERE id = $1 RETURNING debug_until', [id, hours]);
        await this.audit.record({ adminId: admin.id, action: 'user.debug-on', target: `user:${id}`, reason, after: { until: rows[0].debug_until } });
        break;
      }
      case 'debug-off':
        await this.db.query('UPDATE users SET debug_until = NULL WHERE id = $1', [id]);
        await this.audit.record({ adminId: admin.id, action: 'user.debug-off', target: `user:${id}`, reason });
        break;
      case 'delete':
        // Recorded first: after deletion there is nothing left to point at.
        await this.audit.record({ adminId: admin.id, action: 'user.delete', target: `user:${id}`, reason, before: { status: u.status, createdAt: u.created_at } });
        await this.users.deleteAccount(id);
        return { deleted: true };
    }
    return this.detail(id);
  }

  /** Takes Droplets back (for example ones given by mistake); never below zero. */
  private async takeDroplets(id: string, amount: number, reason: string, admin: AdminUser) {
    if (!Number.isInteger(amount) || amount < 1 || amount > 100_000) throw new BadRequestException('Amount: 1 to 100,000 Droplets');
    const client = await this.db.connect();
    try {
      await client.query('BEGIN');
      await client.query('SELECT pg_advisory_xact_lock(hashtext($1))', [`wallet:${id}`]);
      const balance = await this.progress.balance(id, client);
      if (amount > balance) throw new BadRequestException(`They only have ${balance} Droplets`);
      await client.query("INSERT INTO wallet_txns (user_id, delta, reason, ref) VALUES ($1, $2, 'admin_take', $3)", [id, -amount, admin.email]);
      await client.query('COMMIT');
    } catch (e) {
      await client.query('ROLLBACK');
      throw e;
    } finally {
      client.release();
    }
    await this.audit.record({ adminId: admin.id, action: 'user.take-droplets', target: `user:${id}`, reason, after: { amount } });
  }

  /**
   * Everything that happened to one account, newest first: water logged and removed, daily totals,
   * Droplets, buddies, purchases, Premium changes, friends, errors the app hit, and support's actions.
   * Page with `before` (the time of the last item you got).
   */
  async activity(id: string, before: string | undefined, kinds: string | undefined) {
    await this.row(id);
    const at = before && !Number.isNaN(Date.parse(before)) ? new Date(before) : null;
    const wanted = (kinds ?? '').split(',').filter(Boolean);
    const per = 100;
    const { rows } = await this.db.query(
      `WITH u AS (SELECT tz, created_at FROM users WHERE id = $1),
       lim AS (SELECT COALESCE($2::timestamptz, 'infinity') AS before)
       SELECT * FROM (
         (SELECT d.logged_at AS at, 'water' AS kind, 'Logged ' || d.amount_ml || ' ml' AS title,
                 CASE WHEN d.deleted_at IS NOT NULL THEN 'removed later' WHEN d.source <> 'app' THEN 'from ' || d.source END AS detail
          FROM drink_logs d, lim WHERE d.user_id = $1 AND d.logged_at < lim.before ORDER BY d.logged_at DESC LIMIT $3)
         UNION ALL
         (SELECT d.deleted_at, 'water', 'Removed ' || d.amount_ml || ' ml',
                 'logged ' || to_char(d.logged_at AT TIME ZONE u.tz, 'DD Mon HH24:MI')
          FROM drink_logs d, u, lim WHERE d.user_id = $1 AND d.deleted_at IS NOT NULL AND d.deleted_at < lim.before
          ORDER BY d.deleted_at DESC LIMIT $3)
         UNION ALL
         (SELECT ((t.day + 1)::timestamp AT TIME ZONE u.tz) - interval '1 second', 'day',
                 'Day total ' || t.total_ml || ' of ' || t.goal_ml || ' ml', CASE WHEN t.met THEN 'goal reached' ELSE 'goal missed' END
          FROM daily_totals t, u, lim WHERE t.user_id = $1 AND ((t.day + 1)::timestamp AT TIME ZONE u.tz) - interval '1 second' < lim.before
          ORDER BY t.day DESC LIMIT $3)
         UNION ALL
         (SELECT w.created_at, 'droplets', CASE WHEN w.delta > 0 THEN '+' ELSE '' END || w.delta || ' Droplets',
                 w.reason || COALESCE(' · ' || w.ref, '')
          FROM wallet_txns w, lim WHERE w.user_id = $1 AND w.created_at < lim.before ORDER BY w.created_at DESC LIMIT $3)
         UNION ALL
         (SELECT up.acquired_at, 'buddy', 'Adopted ' || p.name, NULL
          FROM user_pets up JOIN pets p ON p.id = up.pet_id, lim WHERE up.user_id = $1 AND up.acquired_at < lim.before
          ORDER BY up.acquired_at DESC LIMIT $3)
         UNION ALL
         (SELECT p.charged_at, 'payment',
                 CASE p.kind WHEN 'pack' THEN 'Bought ' || p.product_id ELSE 'Paid for Premium ' || COALESCE(p.plan, p.product_id) END,
                 p.order_id || COALESCE(' · ' || to_char(p.amount_micros / 1e6, 'FM999999990.00') || ' ' || p.currency, '')
                   || CASE WHEN p.refunded_at IS NOT NULL THEN ' · refunded' ELSE '' END
          FROM payments p, lim WHERE p.user_id = $1 AND p.charged_at < lim.before ORDER BY p.charged_at DESC LIMIT $3)
         UNION ALL
         (SELECT b.received_at, 'billing', 'Google Play: ' || replace(b.event_type, '_', ' '), NULL
          FROM billing_events b, lim WHERE b.user_id = $1 AND b.received_at < lim.before ORDER BY b.received_at DESC LIMIT $3)
         UNION ALL
         (SELECT f.created_at, 'friends', CASE f.status WHEN 'accepted' THEN 'Became friends with someone' ELSE 'Friend request (' || f.status || ')' END, NULL
          FROM friendships f, lim WHERE (f.user_a = $1 OR f.user_b = $1) AND f.created_at < lim.before ORDER BY f.created_at DESC LIMIT $3)
         UNION ALL
         (SELECT n.created_at, 'friends', CASE WHEN n.from_user = $1 THEN 'Sent a nudge' ELSE 'Got a nudge' END, NULL
          FROM nudges n, lim WHERE (n.from_user = $1 OR n.to_user = $1) AND n.created_at < lim.before ORDER BY n.created_at DESC LIMIT $3)
         UNION ALL
         (SELECT l.at, 'error', COALESCE(l.status || ' ', '') || COALESCE(l.method || ' ' || l.route, l.source), l.message
          FROM server_logs l, lim WHERE l.user_id = $1 AND l.level <> 'info' AND l.at < lim.before ORDER BY l.at DESC LIMIT $3)
         UNION ALL
         (SELECT a.at, 'support', replace(a.action, 'user.', 'Support: '), COALESCE(a.reason, '') || COALESCE(' · ' || ad.email, '')
          FROM audit_log a LEFT JOIN admin_users ad ON ad.id = a.admin_id, lim WHERE a.target = 'user:' || $1 AND a.at < lim.before
          ORDER BY a.at DESC LIMIT $3)
         UNION ALL
         (SELECT u.created_at, 'account', 'Joined', NULL FROM u, lim WHERE u.created_at < lim.before)
       ) events
       WHERE ($4::text[] IS NULL OR kind = ANY($4))
       ORDER BY at DESC LIMIT $3`,
      [id, at, per, wanted.length ? wanted : null],
    );
    return {
      items: rows.map((r) => ({ at: r.at, kind: r.kind, title: r.title, detail: r.detail })),
      // Older items exist when a full page came back.
      nextBefore: rows.length === per ? rows[rows.length - 1].at : null,
    };
  }

  async addNote(id: string, text: string, admin: AdminUser) {
    await this.row(id);
    const clean = text.trim();
    if (!clean) throw new BadRequestException('Write the note first');
    await this.db.query('INSERT INTO support_notes (user_id, admin_id, text) VALUES ($1, $2, $3)', [id, admin.id, clean]);
    await this.audit.record({ adminId: admin.id, action: 'user.note', target: `user:${id}` });
    return this.detail(id);
  }
}
