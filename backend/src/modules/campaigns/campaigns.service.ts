import { BadRequestException, ConflictException, Inject, Injectable, Logger, NotFoundException } from '@nestjs/common';
import { Pool } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';
import { bannedWord } from '../app-config/messages';
import { ENTITLED_STATES } from '../billing/billing.service';
import { PushSender, PushService } from '../notifications/push';

/** Who gets a campaign. Every condition given must hold; none means everyone. */
export interface Audience {
  /** Two-letter country codes, as the phone reports them. */
  countries?: string[];
  minAppVersion?: number;
  premium?: 'premium' | 'free';
  /** Logged water at least once in the last N days. */
  activeWithinDays?: number;
  /** Hasn't opened the app for N days or more (win-back). */
  inactiveForDays?: number;
  /** Joined in the last N days. */
  joinedWithinDays?: number;
  /** Only these users (internal IDs). */
  userIds?: string[];
}

export interface CampaignInput {
  title?: string;
  body?: string;
  link?: string | null;
  audience?: Audience;
}

/** Screens a campaign can open in the app (waterbuddy://open/<screen>). */
export const LINKS = ['home', 'stats', 'friends', 'collection', 'more', 'shop', 'premium', 'pet'] as const;

/** At most this many campaign pushes per user in any 7 days. */
export const WEEKLY_LIMIT = 2;
const BATCH = 500;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const MAX = { title: 60, body: 180 };

/**
 * Push campaigns from the admin panel. Sending goes through matching users in batches of 500, in
 * id order, remembering where it got to, so a run that stops (a deploy, a timeout) carries on from
 * there with the next run (Cloud Scheduler calls POST /v1/campaigns/run every few minutes). Nobody
 * gets the same campaign twice, or more than WEEKLY_LIMIT campaigns a week.
 */
@Injectable()
export class CampaignsService {
  private readonly log = new Logger(CampaignsService.name);

  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly audit: AuditService,
    private readonly push: PushService,
    private readonly sender: PushSender,
  ) {}

  // --- Admin --------------------------------------------------------------------------

  /** Newest first, with how many people tapped each one. */
  async list(id?: string) {
    const { rows } = await this.db.query(
      `SELECT c.*, a.email AS created_by_email,
              (SELECT count(*) FROM notification_sends n
               WHERE n.source = 'campaign' AND n.template_or_campaign_id = c.id AND n.opened_at IS NOT NULL)::int AS opened
       FROM campaigns c LEFT JOIN admin_users a ON a.id = c.created_by
       WHERE $1::bigint IS NULL OR c.id = $1
       ORDER BY c.created_at DESC, c.id DESC LIMIT 200`,
      [id ?? null],
    );
    return rows.map(toCampaign);
  }

  async get(id: string) {
    const [c] = /^\d+$/.test(id) ? await this.list(id) : [];
    if (!c) throw new NotFoundException('No such campaign');
    return c;
  }

  async create(input: CampaignInput, admin: AdminUser) {
    const c = this.validate(input);
    const { rows } = await this.db.query(
      `INSERT INTO campaigns (title, body, deep_link, audience, status, created_by, updated_by)
       VALUES ($1, $2, $3, $4, 'draft', $5, $5) RETURNING id`,
      [c.title, c.body, c.link, JSON.stringify(c.audience), admin.id],
    );
    await this.audit.record({ adminId: admin.id, action: 'campaign.create', target: `campaign:${rows[0].id}`, after: c });
    return this.get(String(rows[0].id));
  }

  async update(id: string, input: CampaignInput, admin: AdminUser) {
    const before = await this.row(id);
    if (!['draft', 'scheduled'].includes(before.status)) throw new ConflictException(`A ${before.status} campaign can't be changed`);
    const c = this.validate({
      title: input.title ?? before.title,
      body: input.body ?? before.body,
      link: input.link === undefined ? before.deep_link : input.link,
      audience: input.audience ?? before.audience,
    });
    await this.db.query(
      'UPDATE campaigns SET title = $2, body = $3, deep_link = $4, audience = $5, updated_by = $6, updated_at = now() WHERE id = $1',
      [id, c.title, c.body, c.link, JSON.stringify(c.audience), admin.id],
    );
    await this.audit.record({ adminId: admin.id, action: 'campaign.update', target: `campaign:${id}`, before: pick(before), after: c });
    return this.get(id);
  }

  async remove(id: string, admin: AdminUser) {
    const c = await this.row(id);
    if (!['draft', 'canceled'].includes(c.status)) throw new ConflictException('Only drafts and cancelled campaigns can be deleted');
    await this.db.query('DELETE FROM campaigns WHERE id = $1', [id]);
    await this.audit.record({ adminId: admin.id, action: 'campaign.delete', target: `campaign:${id}`, before: pick(c) });
    return { deleted: true };
  }

  /** How many people match, how many have a phone that gets pushes, and how many it would reach now. */
  async estimate(audience: Audience | undefined) {
    const a = cleanAudience(audience);
    const params: unknown[] = [];
    const where = audienceSql(a, params);
    params.push(WEEKLY_LIMIT);
    const { rows } = await this.db.query(
      `SELECT count(*)::int AS matched,
              count(*) FILTER (WHERE EXISTS (SELECT 1 FROM devices d WHERE d.user_id = u.id))::int AS reachable,
              count(*) FILTER (WHERE EXISTS (SELECT 1 FROM devices d WHERE d.user_id = u.id)
                AND (SELECT count(*) FROM notification_sends n
                     WHERE n.user_id = u.id AND n.source = 'campaign' AND n.sent_at > now() - interval '7 days') < $${params.length})::int AS will_get
       FROM users u WHERE ${where}`,
      params,
    );
    return { ...rows[0], weeklyLimit: WEEKLY_LIMIT };
  }

  /** Sends the campaign to one person (by user ID or Support ID) to check how it looks. Not counted. */
  async test(id: string, who: string, admin: AdminUser) {
    const c = await this.row(id);
    const ref = who.trim();
    const { rows } = await this.db.query('SELECT id FROM users WHERE firebase_uid = $1 OR id = $2::uuid', [ref, UUID.test(ref) ? ref : null]);
    const user = rows[0];
    if (!user) throw new NotFoundException('No user with that ID or Support ID');
    const delivered = await this.push.sendToUser(user.id, 'campaign_test', message(c));
    await this.audit.record({ adminId: admin.id, action: 'campaign.test', target: `campaign:${id}`, after: { userId: user.id, delivered } });
    if (!delivered) throw new BadRequestException("That user's phone can't get pushes (no app installed, or notifications were never set up)");
    return { delivered };
  }

  async schedule(id: string, at: string, admin: AdminUser) {
    const c = await this.row(id);
    if (!['draft', 'scheduled'].includes(c.status)) throw new ConflictException(`A ${c.status} campaign can't be scheduled`);
    const when = new Date(at);
    if (Number.isNaN(when.getTime())) throw new BadRequestException('Pick a date and time');
    if (when.getTime() < Date.now() - 60_000) throw new BadRequestException('That time has passed; use Send now instead');
    if (when.getTime() > Date.now() + 90 * 86_400_000) throw new BadRequestException('Schedule at most 90 days ahead');
    await this.db.query("UPDATE campaigns SET status = 'scheduled', scheduled_at = $2, updated_by = $3, updated_at = now() WHERE id = $1", [id, when, admin.id]);
    await this.audit.record({ adminId: admin.id, action: 'campaign.schedule', target: `campaign:${id}`, after: { at: when } });
    return this.get(id);
  }

  /** Starts sending and does the first batches straight away; the scheduled runs finish the rest. */
  async sendNow(id: string, admin: AdminUser) {
    const c = await this.row(id);
    if (!['draft', 'scheduled'].includes(c.status)) throw new ConflictException(`A ${c.status} campaign can't be sent`);
    await this.db.query(
      "UPDATE campaigns SET status = 'sending', scheduled_at = now(), started_at = now(), updated_by = $2, updated_at = now() WHERE id = $1",
      [id, admin.id],
    );
    await this.audit.record({ adminId: admin.id, action: 'campaign.send', target: `campaign:${id}` });
    await this.drain(id, 8_000);
    return this.get(id);
  }

  /** For a campaign still sending (if the scheduled runs aren't set up, e.g. on a laptop). */
  async continueSending(id: string) {
    await this.drain(id, 8_000);
    return this.get(id);
  }

  async cancel(id: string, admin: AdminUser) {
    const c = await this.row(id);
    if (!['scheduled', 'sending'].includes(c.status)) throw new ConflictException(`A ${c.status} campaign can't be cancelled`);
    await this.db.query("UPDATE campaigns SET status = 'canceled', finished_at = now(), updated_by = $2, updated_at = now() WHERE id = $1", [id, admin.id]);
    await this.audit.record({ adminId: admin.id, action: 'campaign.cancel', target: `campaign:${id}`, before: { status: c.status, sent: c.sent } });
    return this.get(id);
  }

  // --- App and scheduler ---------------------------------------------------------------

  /** The app reports a tap on a campaign push (for the open rate). */
  async opened(userId: string, id: string) {
    if (!/^\d+$/.test(id)) return { ok: true };
    await this.db.query(
      `UPDATE notification_sends SET opened_at = now()
       WHERE user_id = $1 AND source = 'campaign' AND template_or_campaign_id = $2 AND opened_at IS NULL`,
      [userId, id],
    );
    return { ok: true };
  }

  /** Every few minutes: starts scheduled campaigns whose time has come and sends more batches of running ones. */
  async runDue(budgetMs = 20_000) {
    const start = Date.now();
    await this.db.query(
      "UPDATE campaigns SET status = 'sending', started_at = COALESCE(started_at, now()) WHERE status = 'scheduled' AND scheduled_at <= now()",
    );
    const { rows } = await this.db.query("SELECT id FROM campaigns WHERE status = 'sending' ORDER BY scheduled_at, id");
    for (const r of rows) {
      const left = budgetMs - (Date.now() - start);
      if (left <= 0) break;
      await this.drain(String(r.id), left);
    }
    return { running: rows.length };
  }

  /** Sends batches until the campaign is done, stopped, busy elsewhere, or the time is up. */
  private async drain(id: string, budgetMs: number) {
    const start = Date.now();
    while (Date.now() - start < budgetMs) {
      if ((await this.runOne(id)) !== 'more') return;
    }
  }

  /** One batch, while holding a lock so two runs never send the same batch. */
  private async runOne(id: string): Promise<'more' | 'done' | 'busy' | 'stopped'> {
    const client = await this.db.connect();
    const key = `campaign:${id}`;
    try {
      const { rows } = await client.query('SELECT pg_try_advisory_lock(hashtext($1)) AS ok', [key]);
      if (!rows[0].ok) return 'busy';
      try {
        const { rows: found } = await client.query('SELECT * FROM campaigns WHERE id = $1', [id]);
        const c = found[0];
        if (!c || c.status !== 'sending') return 'stopped';
        return await this.batch(c);
      } finally {
        await client.query('SELECT pg_advisory_unlock(hashtext($1))', [key]);
      }
    } finally {
      client.release();
    }
  }

  private async batch(c: CampaignRow): Promise<'more' | 'done' | 'stopped'> {
    const params: unknown[] = [];
    const where = audienceSql(cleanAudience(c.audience), params);
    params.push(c.cursor_user, c.id, BATCH);
    const { rows } = await this.db.query<{ id: string; tokens: string[] | null; recent: number; already: boolean }>(
      `SELECT u.id,
              (SELECT array_agg(d.fcm_token) FROM devices d WHERE d.user_id = u.id) AS tokens,
              (SELECT count(*) FROM notification_sends n
               WHERE n.user_id = u.id AND n.source = 'campaign' AND n.sent_at > now() - interval '7 days')::int AS recent,
              EXISTS (SELECT 1 FROM notification_sends n
                      WHERE n.user_id = u.id AND n.source = 'campaign' AND n.template_or_campaign_id = $${params.length - 1}) AS already
       FROM users u
       WHERE ${where} AND ($${params.length - 2}::uuid IS NULL OR u.id > $${params.length - 2}::uuid)
       ORDER BY u.id LIMIT $${params.length}`,
      params,
    );
    const eligible = rows.filter((r) => !r.already && r.tokens?.length && r.recent < WEEKLY_LIMIT);
    const skipped = rows.filter((r) => !r.already && !(r.tokens?.length && r.recent < WEEKLY_LIMIT)).length;
    let sent: string[] = [];
    let failed = 0;
    if (eligible.length) {
      const tokens = eligible.flatMap((r) => r.tokens!);
      let dead: string[];
      try {
        dead = await this.sender.send(tokens, message(c));
      } catch (e) {
        // Nothing is marked done, so the next run tries this batch again.
        this.log.error(`Campaign ${c.id}: sending a batch failed: ${e}`);
        return 'stopped';
      }
      const gone = new Set(dead);
      if (dead.length) await this.db.query('DELETE FROM devices WHERE fcm_token = ANY($1::text[])', [dead]);
      sent = eligible.filter((r) => r.tokens!.some((t) => !gone.has(t))).map((r) => r.id);
      failed = eligible.length - sent.length;
      if (sent.length) {
        await this.db.query(
          `INSERT INTO notification_sends (user_id, source, template_or_campaign_id)
           SELECT u, 'campaign', $2 FROM unnest($1::uuid[]) AS u`,
          [sent, c.id],
        );
      }
    }
    const done = rows.length < BATCH;
    await this.db.query(
      `UPDATE campaigns SET cursor_user = COALESCE($2, cursor_user), sent = sent + $3, skipped = skipped + $4, failed = failed + $5,
              status = CASE WHEN $6 AND status = 'sending' THEN 'sent' ELSE status END,
              finished_at = CASE WHEN $6 AND status = 'sending' THEN now() ELSE finished_at END
       WHERE id = $1`,
      [c.id, rows.length ? rows[rows.length - 1].id : null, sent.length, skipped, failed, done],
    );
    return done ? 'done' : 'more';
  }

  private async row(id: string): Promise<CampaignRow> {
    if (!/^\d+$/.test(id)) throw new NotFoundException('No such campaign');
    const { rows } = await this.db.query('SELECT * FROM campaigns WHERE id = $1', [id]);
    if (!rows[0]) throw new NotFoundException('No such campaign');
    return rows[0];
  }

  private validate(input: CampaignInput) {
    const title = (input.title ?? '').trim();
    const body = (input.body ?? '').trim();
    if (!title) throw new BadRequestException('Write a title');
    if (!body) throw new BadRequestException('Write the message');
    if (title.length > MAX.title) throw new BadRequestException(`The title is at most ${MAX.title} characters`);
    if (body.length > MAX.body) throw new BadRequestException(`The message is at most ${MAX.body} characters`);
    const hit = bannedWord(`${title} ${body}`);
    if (hit) throw new BadRequestException(`"${hit}" breaks the copy rules: the buddy never suffers and we never shame the user`);
    const link = input.link || null;
    if (link && !(LINKS as readonly string[]).includes(link)) throw new BadRequestException(`Opens: one of ${LINKS.join(', ')}`);
    return { title, body, link, audience: cleanAudience(input.audience) };
  }
}

interface CampaignRow {
  id: string;
  title: string;
  body: string;
  deep_link: string | null;
  audience: Audience;
  status: string;
  scheduled_at: Date | null;
  started_at: Date | null;
  finished_at: Date | null;
  cursor_user: string | null;
  sent: number;
  skipped: number;
  failed: number;
  created_at: Date;
}

function message(c: Pick<CampaignRow, 'id' | 'title' | 'body' | 'deep_link'>) {
  return { title: c.title, body: c.body, data: { type: 'campaign', campaignId: String(c.id), link: c.deep_link ?? 'home' } };
}

const pick = (c: CampaignRow) => ({ title: c.title, body: c.body, link: c.deep_link, audience: c.audience, status: c.status });

function toCampaign(r: CampaignRow & { created_by_email: string | null; opened: number }) {
  return {
    id: String(r.id),
    title: r.title,
    body: r.body,
    link: r.deep_link,
    audience: r.audience ?? {},
    status: r.status,
    scheduledAt: r.scheduled_at,
    startedAt: r.started_at,
    finishedAt: r.finished_at,
    sent: r.sent,
    skipped: r.skipped,
    failed: r.failed,
    opened: r.opened,
    createdAt: r.created_at,
    createdBy: r.created_by_email,
  };
}

const days = (v: unknown, name: string) => {
  if (v === undefined || v === null || v === '') return undefined;
  const n = Number(v);
  if (!Number.isInteger(n) || n < 1 || n > 365) throw new BadRequestException(`${name}: 1 to 365 days`);
  return n;
};

/** Checks and tidies an audience from the panel. */
export function cleanAudience(a: Audience | undefined): Audience {
  if (!a || typeof a !== 'object') return {};
  const out: Audience = {};
  if (Array.isArray(a.countries) && a.countries.length) {
    const codes = a.countries.map((c) => String(c).trim().toUpperCase()).filter(Boolean);
    if (codes.some((c) => !/^[A-Z]{2}$/.test(c))) throw new BadRequestException('Countries: two-letter codes like IN');
    out.countries = [...new Set(codes)];
  }
  if (a.minAppVersion !== undefined && a.minAppVersion !== null) {
    if (!Number.isInteger(Number(a.minAppVersion)) || Number(a.minAppVersion) < 1) throw new BadRequestException('App version: a whole number');
    out.minAppVersion = Number(a.minAppVersion);
  }
  if (a.premium) {
    if (a.premium !== 'premium' && a.premium !== 'free') throw new BadRequestException('Premium: premium or free');
    out.premium = a.premium;
  }
  const active = days(a.activeWithinDays, 'Active within');
  const inactive = days(a.inactiveForDays, 'Away for');
  const joined = days(a.joinedWithinDays, 'Joined within');
  if (active) out.activeWithinDays = active;
  if (inactive) out.inactiveForDays = inactive;
  if (joined) out.joinedWithinDays = joined;
  if (Array.isArray(a.userIds) && a.userIds.length) {
    const ids = [...new Set(a.userIds.map((u) => String(u).trim()).filter(Boolean))];
    if (ids.some((u) => !UUID.test(u))) throw new BadRequestException('User IDs: the long IDs from user pages');
    if (ids.length > 1000) throw new BadRequestException('At most 1000 user IDs');
    out.userIds = ids;
  }
  return out;
}

/** The WHERE clause for an audience (users table as `u`); adds its values to [params]. */
export function audienceSql(a: Audience, params: unknown[]): string {
  const p = (v: unknown) => {
    params.push(v);
    return `$${params.length}`;
  };
  const where = ["u.status = 'active'"];
  if (a.countries?.length) where.push(`upper(u.country) = ANY(${p(a.countries)}::text[])`);
  if (a.minAppVersion) where.push(`u.app_version >= ${p(a.minAppVersion)}`);
  if (a.joinedWithinDays) where.push(`u.created_at > now() - make_interval(days => ${p(a.joinedWithinDays)})`);
  if (a.activeWithinDays) {
    where.push(`EXISTS (SELECT 1 FROM daily_totals t WHERE t.user_id = u.id AND t.total_ml > 0 AND t.day >= current_date - ${p(a.activeWithinDays)}::int)`);
  }
  if (a.inactiveForDays) where.push(`COALESCE(u.last_seen_at, u.created_at) < now() - make_interval(days => ${p(a.inactiveForDays)})`);
  if (a.premium) {
    const states = p(ENTITLED_STATES);
    const premium = `(EXISTS (SELECT 1 FROM subscriptions s WHERE s.user_id = u.id AND s.state = ANY(${states}::text[]) AND (s.expires_at IS NULL OR s.expires_at > now()))
      OR EXISTS (SELECT 1 FROM promo_entitlements pe WHERE pe.user_id = u.id AND pe.revoked_at IS NULL AND pe.expires_at > now()))`;
    where.push(a.premium === 'premium' ? premium : `NOT ${premium}`);
  }
  if (a.userIds?.length) where.push(`u.id = ANY(${p(a.userIds)}::uuid[])`);
  return where.join(' AND ');
}
