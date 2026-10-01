import { BadRequestException, ConflictException, Inject, Injectable, NotFoundException } from '@nestjs/common';
import { Pool } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';
import { validateVariants, Variant } from '../app-config/experiments';
import { AppConfigService } from '../app-config/app-config.service';
import { BillingService, ENTITLED_STATES } from '../billing/billing.service';

export interface ExperimentInput {
  key?: string;
  description?: string;
  variants?: unknown;
  active?: boolean;
}

/**
 * Payments (mirrors Play; refunds and cancellations happen in Play Console), promo Premium,
 * and paywall experiments.
 */
@Injectable()
export class AdminBillingService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly audit: AuditService,
    private readonly billing: BillingService,
    private readonly appConfig: AppConfigService,
  ) {}

  async summary() {
    const [plans, flow, promos, packs] = await Promise.all([
      this.db.query(
        `SELECT COALESCE(base_plan, product_id) AS plan, count(*)::int AS subscribers,
                count(*) FILTER (WHERE in_trial)::int AS in_trial,
                count(*) FILTER (WHERE state = 'grace')::int AS in_grace,
                count(*) FILTER (WHERE state = 'canceled')::int AS canceling,
                -- Monthly revenue estimate from the price shown when bought (yearly plans / 12).
                COALESCE(sum(CASE WHEN in_trial THEN 0
                                  WHEN COALESCE(base_plan, '') ILIKE '%year%' THEN price_micros / 12
                                  ELSE price_micros END), 0)::bigint AS mrr_micros,
                max(currency) AS currency
         FROM subscriptions WHERE state = ANY($1) AND (expires_at IS NULL OR expires_at > now())
         GROUP BY 1 ORDER BY 2 DESC`,
        [ENTITLED_STATES],
      ),
      this.db.query(
        `SELECT
           (SELECT count(*) FROM subscriptions WHERE created_at > now() - interval '30 days')::int AS new_30d,
           (SELECT count(*) FROM billing_events WHERE event_type IN ('expired', 'revoked') AND received_at > now() - interval '30 days')::int AS churned_30d,
           (SELECT count(*) FROM billing_events WHERE event_type = 'refunded' AND received_at > now() - interval '30 days')::int AS refunds_30d,
           (SELECT count(*) FROM subscriptions WHERE state = 'on_hold')::int AS on_hold,
           (SELECT count(*) FROM subscriptions WHERE NOT acknowledged AND state = ANY($1))::int AS unacknowledged`,
        [ENTITLED_STATES],
      ),
      this.db.query("SELECT count(DISTINCT user_id)::int AS n FROM promo_entitlements WHERE revoked_at IS NULL AND expires_at > now()"),
      this.db.query(
        `SELECT product_id, count(*)::int AS sold, COALESCE(sum(price_micros), 0)::bigint AS revenue_micros, max(currency) AS currency,
                count(*) FILTER (WHERE refunded_at IS NOT NULL)::int AS refunded
         FROM product_purchases WHERE created_at > now() - interval '30 days' GROUP BY 1 ORDER BY 1`,
      ),
    ]);
    return {
      plans: plans.rows.map((p) => ({ ...p, mrrMicros: Number(p.mrr_micros) })),
      ...flow.rows[0],
      promoPremium: promos.rows[0].n,
      packs30d: packs.rows.map((p) => ({ productId: p.product_id, sold: p.sold, refunded: p.refunded, revenueMicros: Number(p.revenue_micros), currency: p.currency })),
    };
  }

  async listSubscriptions(state: string | undefined) {
    const { rows } = await this.db.query(
      `SELECT s.user_id, s.product_id, s.base_plan, s.state, s.expires_at, s.auto_renew, s.in_trial, s.acknowledged,
              s.latest_order_id, s.price_micros, s.currency, s.started_at, s.created_at, s.updated_at
       FROM subscriptions s WHERE ($1::text IS NULL OR s.state = $1) ORDER BY s.updated_at DESC LIMIT 200`,
      [state || null],
    );
    return rows;
  }

  /** Premium status and payment history on a user's admin page. */
  async userBilling(userId: string) {
    const [entitlement, subs, events, promos, packs, payments] = await Promise.all([
      this.billing.entitlement(userId),
      this.db.query(
        'SELECT product_id, base_plan, state, expires_at, auto_renew, in_trial, latest_order_id, created_at FROM subscriptions WHERE user_id = $1 ORDER BY created_at DESC',
        [userId],
      ),
      this.db.query('SELECT id, event_type, purchase_token IS NOT NULL AS has_token, received_at FROM billing_events WHERE user_id = $1 ORDER BY received_at DESC LIMIT 50', [userId]),
      this.db.query(
        `SELECT p.id, p.expires_at, p.reason, p.created_at, p.revoked_at, a.email AS granted_by
         FROM promo_entitlements p LEFT JOIN admin_users a ON a.id = p.granted_by WHERE p.user_id = $1 ORDER BY p.created_at DESC`,
        [userId],
      ),
      this.db.query(
        'SELECT product_id, order_id, droplets, price_micros, currency, refunded_at, created_at FROM product_purchases WHERE user_id = $1 ORDER BY created_at DESC LIMIT 50',
        [userId],
      ),
      this.db.query(
        `SELECT order_id, kind, product_id, plan, amount_micros, currency, charged_at, refunded_at
         FROM payments WHERE user_id = $1 ORDER BY charged_at DESC LIMIT 100`,
        [userId],
      ),
    ]);
    // What they've paid in total (refunds left out), per currency.
    const paid: Record<string, number> = {};
    for (const p of payments.rows) if (!p.refunded_at && p.amount_micros != null) paid[p.currency ?? '?'] = (paid[p.currency ?? '?'] ?? 0) + Number(p.amount_micros);
    return {
      entitlement,
      subscriptions: subs.rows,
      events: events.rows.map((e) => ({ ...e, id: String(e.id) })),
      promos: promos.rows.map((p) => ({ ...p, id: String(p.id) })),
      packs: packs.rows.map((p) => ({ ...p, price_micros: p.price_micros == null ? null : Number(p.price_micros) })),
      payments: payments.rows.map((p) => ({ ...p, amount_micros: p.amount_micros == null ? null : Number(p.amount_micros) })),
      paid,
    };
  }

  /** "Re-check with Google Play": asks Play about this user's subscriptions right now. */
  async recheck(userId: string, reason: string, admin: AdminUser) {
    const result = await this.billing.recheckUser(userId);
    await this.audit.record({ adminId: admin.id, action: 'user.recheck-premium', target: `user:${userId}`, reason, after: result });
    this.appConfig.invalidate();
    return result;
  }

  /** Premium as a promo (support compensation, creators, the team), never a fake purchase. Up to 10 years. */
  async grantPremium(userId: string, days: number, reason: string, admin: AdminUser) {
    if (!Number.isInteger(days) || days < 1 || days > 3650) throw new BadRequestException('Days: 1 to 3650');
    const exists = await this.db.query('SELECT 1 FROM users WHERE id = $1', [userId]);
    if (!exists.rows[0]) throw new NotFoundException('No such user');
    const { rows } = await this.db.query(
      `INSERT INTO promo_entitlements (user_id, expires_at, reason, granted_by) VALUES ($1, now() + make_interval(days => $2), $3, $4) RETURNING expires_at`,
      [userId, days, reason, admin.id],
    );
    await this.audit.record({ adminId: admin.id, action: 'user.grant-premium', target: `user:${userId}`, reason, after: { days, until: rows[0].expires_at } });
    this.appConfig.invalidate();
  }

  async revokePremium(userId: string, reason: string, admin: AdminUser) {
    const { rowCount } = await this.db.query(
      'UPDATE promo_entitlements SET revoked_at = now() WHERE user_id = $1 AND revoked_at IS NULL AND expires_at > now()',
      [userId],
    );
    if (!rowCount) throw new BadRequestException('No promo Premium to take back (Play subscriptions are refunded in Play Console)');
    await this.audit.record({ adminId: admin.id, action: 'user.revoke-premium', target: `user:${userId}`, reason });
  }

  // --- Experiments ---------------------------------------------------------------------

  async listExperiments() {
    const { rows } = await this.db.query(
      `SELECT e.key, e.description, e.variants, e.active, e.started_at, e.ended_at, e.updated_at, a.email AS updated_by
       FROM experiments e LEFT JOIN admin_users a ON a.id = e.updated_by ORDER BY e.active DESC, e.key`,
    );
    // Per variant: people assigned, and how many started Premium after being assigned.
    const results = await this.db.query(
      `SELECT x.experiment_key, x.variant, count(*)::int AS assigned,
              count(*) FILTER (WHERE EXISTS (
                SELECT 1 FROM subscriptions s WHERE s.user_id = x.user_id AND COALESCE(s.started_at, s.created_at) >= x.assigned_at
              ))::int AS converted
       FROM experiment_assignments x GROUP BY 1, 2`,
    );
    return rows.map((e) => ({
      key: e.key,
      description: e.description,
      variants: (e.variants as Variant[]).map((v) => {
        const r = results.rows.find((x) => x.experiment_key === e.key && x.variant === v.key);
        const assigned = r?.assigned ?? 0;
        const converted = r?.converted ?? 0;
        return { ...v, assigned, converted, rate: assigned ? Math.round((converted / assigned) * 1000) / 10 : null };
      }),
      active: e.active,
      startedAt: e.started_at,
      endedAt: e.ended_at,
      updatedAt: e.updated_at,
      updatedBy: e.updated_by,
    }));
  }

  private variants(input: unknown) {
    try {
      return validateVariants(input);
    } catch (e) {
      throw new BadRequestException(e instanceof Error ? e.message : String(e));
    }
  }

  async createExperiment(input: ExperimentInput, admin: AdminUser) {
    const key = input.key?.trim() ?? '';
    if (!/^[a-z][a-z0-9_]{1,40}$/.test(key)) throw new BadRequestException('Key: lowercase letters, numbers and _');
    const variants = this.variants(input.variants);
    const { rows } = await this.db.query(
      'INSERT INTO experiments (key, description, variants, updated_by) VALUES ($1, $2, $3, $4) ON CONFLICT DO NOTHING RETURNING key',
      [key, input.description ?? '', JSON.stringify(variants), admin.id],
    );
    if (!rows[0]) throw new ConflictException(`An experiment called ${key} already exists`);
    await this.audit.record({ adminId: admin.id, action: 'experiment.create', target: `experiment:${key}`, after: { variants } });
    return (await this.listExperiments()).find((e) => e.key === key);
  }

  /** Starting sets started_at (once); stopping sets ended_at. Assignments are kept for results. */
  async updateExperiment(key: string, input: ExperimentInput, admin: AdminUser) {
    const { rows } = await this.db.query('SELECT * FROM experiments WHERE key = $1', [key]);
    const before = rows[0];
    if (!before) throw new NotFoundException('No such experiment');
    const variants = input.variants === undefined ? before.variants : this.variants(input.variants);
    const active = input.active ?? before.active;
    await this.db.query(
      `UPDATE experiments SET description = $2, variants = $3, active = $4, updated_by = $5, updated_at = now(),
         started_at = CASE WHEN $4 AND started_at IS NULL THEN now() ELSE started_at END,
         ended_at = CASE WHEN NOT $4 AND active THEN now() WHEN $4 THEN NULL ELSE ended_at END
       WHERE key = $1`,
      [key, input.description ?? before.description, JSON.stringify(variants), active, admin.id],
    );
    await this.audit.record({
      adminId: admin.id,
      action: before.active && !active ? 'experiment.stop' : !before.active && active ? 'experiment.start' : 'experiment.update',
      target: `experiment:${key}`,
      before: { active: before.active, variants: before.variants },
      after: { active, variants },
    });
    this.appConfig.invalidate();
    return (await this.listExperiments()).find((e) => e.key === key);
  }
}
