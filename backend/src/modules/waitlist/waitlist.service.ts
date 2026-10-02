import { HttpException, HttpStatus, Inject, Injectable, NotFoundException } from '@nestjs/common';
import { randomBytes } from 'node:crypto';
import { Pool } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';

export interface JoinInput {
  email: string;
  name?: string;
  buddy: 'koi' | 'olli';
  platform?: 'android' | 'iphone';
  source?: string;
  ref?: string;
}

/** Tidies a ?src= / ?ref= value: short, lowercase letters, digits, dashes and underscores only. */
const tag = (v: string | undefined, max: number) => {
  const t = (v ?? '').trim().toLowerCase().replace(/[^a-z0-9_-]/g, '').slice(0, max);
  return t || null;
};

const csvCell = (v: unknown) => {
  const s = v == null ? '' : v instanceof Date ? v.toISOString() : String(v);
  // Quote everything, and stop spreadsheets from running a cell as a formula.
  return `"${(/^[=+\-@]/.test(s) ? `'${s}` : s).replace(/"/g, '""')}"`;
};

/**
 * The waitlist page's sign-ups. Joining twice with the same email keeps the first place in line.
 * A simple per-address limit keeps bots from filling the table.
 */
@Injectable()
export class WaitlistService {
  private readonly recent = new Map<string, number[]>();

  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly audit: AuditService,
  ) {}

  /** At most [LIMIT] sign-ups per address per [WINDOW_MS]. */
  private allow(ip: string) {
    const now = Date.now();
    const hits = (this.recent.get(ip) ?? []).filter((t) => now - t < WINDOW_MS);
    if (hits.length >= LIMIT) throw new HttpException('Too many sign-ups from here. Try again in a few minutes.', HttpStatus.TOO_MANY_REQUESTS);
    hits.push(now);
    this.recent.set(ip, hits);
    if (this.recent.size > 10_000) this.recent.clear();
  }

  async join(input: JoinInput, ip: string) {
    this.allow(ip);
    const email = input.email.trim();
    const name = input.name?.trim().slice(0, 60) || null;
    const ref = tag(input.ref, 16);
    const existing = await this.db.query('SELECT ref_code, created_at FROM waitlist WHERE lower(email) = lower($1)', [email]);
    let row = existing.rows[0];
    const already = !!row;
    if (!row) {
      const inserted = await this.db.query(
        `INSERT INTO waitlist (email, name, buddy, platform, source, referred_by, ref_code)
         VALUES ($1, $2, $3, $4, $5, (SELECT ref_code FROM waitlist WHERE ref_code = $6), $7)
         ON CONFLICT ((lower(email))) DO NOTHING
         RETURNING ref_code, created_at`,
        [email, name, input.buddy, input.platform ?? null, tag(input.source, 32), ref, randomBytes(4).toString('hex')],
      );
      // Two sign-ups with the same email at once: the other one won.
      row = inserted.rows[0] ?? (await this.db.query('SELECT ref_code, created_at FROM waitlist WHERE lower(email) = lower($1)', [email])).rows[0];
    }
    // In SQL: a JavaScript date would drop the microseconds and miss the row itself.
    const place = await this.db.query(
      'SELECT count(*)::int AS n FROM waitlist WHERE created_at <= (SELECT created_at FROM waitlist WHERE ref_code = $1)',
      [row.ref_code],
    );
    return { position: place.rows[0].n as number, refCode: row.ref_code as string, alreadyJoined: already };
  }

  /**
   * The free month for joining before launch: the first time an account with a waitlist email opens
   * the app, it gets [FREE_PREMIUM] of promo Premium. Once per waitlist entry, ever. Returns true when
   * it was granted just now.
   */
  async claimFreePremium(userId: string): Promise<boolean> {
    const { rows } = await this.db.query(
      `WITH entry AS (
         UPDATE waitlist SET claimed_by = $1, claimed_at = now()
         WHERE claimed_at IS NULL AND lower(email) = (SELECT lower(email) FROM users WHERE id = $1 AND email IS NOT NULL)
         RETURNING id
       )
       INSERT INTO promo_entitlements (user_id, expires_at, reason, source)
       SELECT $1, now() + interval '${FREE_PREMIUM}', 'Free month for joining the waitlist before launch', 'waitlist' FROM entry
       RETURNING expires_at`,
      [userId],
    );
    return rows.length > 0;
  }

  async count() {
    const { rows } = await this.db.query('SELECT count(*)::int AS n FROM waitlist');
    return { count: rows[0].n as number };
  }

  /** For the admin panel: totals, sign-ups per week, by buddy and source, top sharers, and the latest people. */
  async summary(search?: string) {
    const q = search?.trim();
    const [totals, weekly, buddies, sources, sharers, people, phones] = await Promise.all([
      this.db.query(
        `SELECT count(*)::int AS total,
                count(*) FILTER (WHERE created_at >= now() - interval '7 days')::int AS last_7d,
                count(*) FILTER (WHERE created_at >= now() - interval '1 day')::int AS last_24h,
                count(*) FILTER (WHERE referred_by IS NOT NULL)::int AS referred,
                count(*) FILTER (WHERE claimed_at IS NOT NULL)::int AS claimed
         FROM waitlist`,
      ),
      this.db.query(
        `SELECT to_char(w, 'YYYY-MM-DD') AS week, count(l.id)::int AS signups
         FROM generate_series(date_trunc('week', now()) - interval '11 weeks', date_trunc('week', now()), interval '1 week') w
         LEFT JOIN waitlist l ON date_trunc('week', l.created_at) = w
         GROUP BY w ORDER BY w`,
      ),
      this.db.query('SELECT buddy, count(*)::int AS signups FROM waitlist GROUP BY buddy ORDER BY signups DESC'),
      this.db.query(`SELECT COALESCE(source, '(direct)') AS source, count(*)::int AS signups FROM waitlist GROUP BY 1 ORDER BY signups DESC LIMIT 20`),
      this.db.query(
        `SELECT r.ref_code, r.name, r.email, count(f.id)::int AS friends
         FROM waitlist r JOIN waitlist f ON f.referred_by = r.ref_code
         GROUP BY r.id ORDER BY friends DESC, r.created_at LIMIT 10`,
      ),
      this.db.query(
        `SELECT id, email, name, buddy, platform, source, referred_by, claimed_at, created_at FROM waitlist
         WHERE $1::text IS NULL OR email ILIKE '%' || $1 || '%' OR name ILIKE '%' || $1 || '%'
         ORDER BY created_at DESC LIMIT 200`,
        [q || null],
      ),
      this.db.query(`SELECT COALESCE(platform, '(not asked)') AS platform, count(*)::int AS signups FROM waitlist GROUP BY 1 ORDER BY signups DESC`),
    ]);
    const t = totals.rows[0];
    return {
      total: t.total,
      last7d: t.last_7d,
      last24h: t.last_24h,
      referred: t.referred,
      claimed: t.claimed,
      weekly: weekly.rows,
      phones: phones.rows,
      buddies: buddies.rows,
      sources: sources.rows,
      sharers: sharers.rows.map((r) => ({ refCode: r.ref_code, name: r.name, email: r.email, friends: r.friends })),
      people: people.rows.map((r) => ({
        id: r.id, email: r.email, name: r.name, buddy: r.buddy, platform: r.platform, source: r.source, referredBy: r.referred_by,
        claimedAt: r.claimed_at, createdAt: r.created_at,
      })),
    };
  }

  async csv() {
    const { rows } = await this.db.query(
      'SELECT created_at, email, name, buddy, platform, source, referred_by, ref_code, claimed_at FROM waitlist ORDER BY created_at',
    );
    const head = 'joined_at,email,name,buddy,phone,source,referred_by,ref_code,free_month_claimed_at';
    const cells = (r: Record<string, unknown>) => [r.created_at, r.email, r.name, r.buddy, r.platform, r.source, r.referred_by, r.ref_code, r.claimed_at];
    return [head, ...rows.map((r) => cells(r).map(csvCell).join(','))].join('\n') + '\n';
  }

  /** Someone asked to be taken off the list. */
  async remove(id: string, admin: AdminUser) {
    const { rows } = await this.db.query('DELETE FROM waitlist WHERE id = $1 RETURNING email', [id]);
    if (!rows[0]) throw new NotFoundException('Not on the waitlist');
    await this.audit.record({ adminId: admin.id, action: 'waitlist.remove', target: `waitlist:${id}` });
    return { removed: true };
  }
}

/** How much Premium joining before launch is worth. */
export const FREE_PREMIUM = '1 month';
const LIMIT = 5;
const WINDOW_MS = 10 * 60_000;
