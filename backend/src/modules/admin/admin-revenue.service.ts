import { BadRequestException, Inject, Injectable } from '@nestjs/common';
import { Pool } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';
import { ENTITLED_STATES } from '../billing/billing.service';

/** An amount per currency (in micros, as Play reports prices), and its US dollar total when every rate is known. */
export interface Money {
  byCurrency: Record<string, number>;
  usd: number | null;
}

export interface MonthRow {
  month: string;
  mrr: Money;
  arr: Money;
  paying: number;
  newSubs: number;
  churnedSubs: number;
  newMrr: Money;
  churnedMrr: Money;
  subscriptionRevenue: Money;
  packRevenue: Money;
  grossRevenue: Money;
  refunds: Money;
  netRevenue: Money;
  afterFee: Money;
  /** Subscriptions that ended this month, as a share of those paying at the start of it (%). */
  churnRate: number | null;
  mau: number;
  newUsers: number;
  /** Paying subscribers as a share of monthly active users (%). */
  payingShare: number | null;
}

/** Google's service fee on subscriptions and on the first $1M a year of other sales. */
const GOOGLE_FEE = 0.15;
const UNKNOWN = '?';

type Amounts = Map<string, number>;

const add = (m: Amounts, currency: string | null, micros: number) => m.set(currency ?? UNKNOWN, (m.get(currency ?? UNKNOWN) ?? 0) + micros);
const scale = (m: Amounts, k: number): Amounts => new Map([...m].map(([c, v]) => [c, Math.round(v * k)]));
const minus = (a: Amounts, b: Amounts): Amounts => {
  const out = new Map(a);
  for (const [c, v] of b) out.set(c, (out.get(c) ?? 0) - v);
  return out;
};
const sum = (...parts: Amounts[]): Amounts => {
  const out: Amounts = new Map();
  for (const p of parts) for (const [c, v] of p) add(out, c, v);
  return out;
};
const pct = (part: number, whole: number) => (whole > 0 ? Math.round((part / whole) * 1000) / 10 : null);

/**
 * Revenue and growth for the owner (and anyone buying the app one day): MRR, ARR, churn, LTV,
 * revenue by month and retention by signup month. Everything comes from the payments ledger (one
 * row per Google Play order) and the activity tables, so each number can be checked by hand.
 * Months are calendar months in UTC.
 */
@Injectable()
export class AdminRevenueService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly audit: AuditService,
  ) {}

  async report(monthsWanted = 24) {
    const months = Math.min(Math.max(Math.trunc(monthsWanted) || 24, 2), 60);
    const [rates, coverage, movements, revenue, users, now, trials, cohorts] = await Promise.all([
      this.rates(),
      // MRR at each month's end (now, for this month): the latest paid charge of each subscription that
      // still covers that moment, as a monthly amount (a yearly charge counts 1/12).
      this.db.query(
        `WITH months AS (
           SELECT m AS month, LEAST(m + interval '1 month', now()) AS t
           FROM generate_series(date_trunc('month', now()) - make_interval(months => $1 - 1), date_trunc('month', now()), interval '1 month') m
         ),
         covering AS (
           SELECT DISTINCT ON (mo.month, p.purchase_token) mo.month, p.currency, p.amount_micros, p.period_months
           FROM months mo
           JOIN payments p ON p.kind = 'subscription' AND p.refunded_at IS NULL
             AND p.charged_at < mo.t AND p.charged_at + make_interval(months => p.period_months) >= mo.t
           ORDER BY mo.month, p.purchase_token, p.charged_at DESC
         )
         SELECT to_char(month, 'YYYY-MM') AS month, currency, count(*)::int AS paying,
                COALESCE(sum(amount_micros / period_months), 0)::bigint AS mrr,
                count(*) FILTER (WHERE amount_micros IS NULL)::int AS unpriced
         FROM covering GROUP BY 1, 2`,
        [months],
      ),
      // New subscriptions (first paid charge) and ended ones (paid time ran out with no renewal), per month.
      this.db.query(
        `WITH paid AS (SELECT * FROM payments WHERE kind = 'subscription' AND refunded_at IS NULL),
         subs AS (
           SELECT purchase_token, min(charged_at) AS first_at, max(charged_at + make_interval(months => period_months)) AS covered_until
           FROM paid GROUP BY 1
         ),
         firsts AS (SELECT DISTINCT ON (purchase_token) purchase_token, currency, amount_micros / period_months AS mrr FROM paid ORDER BY purchase_token, charged_at),
         lasts AS (SELECT DISTINCT ON (purchase_token) purchase_token, currency, amount_micros / period_months AS mrr FROM paid ORDER BY purchase_token, charged_at DESC),
         start AS (SELECT date_trunc('month', now()) - make_interval(months => $1 - 1) AS at)
         SELECT to_char(date_trunc('month', s.first_at), 'YYYY-MM') AS month, 'new' AS kind, f.currency, count(*)::int AS n, COALESCE(sum(f.mrr), 0)::bigint AS mrr
         FROM subs s JOIN firsts f USING (purchase_token), start WHERE s.first_at >= start.at GROUP BY 1, 2, 3
         UNION ALL
         SELECT to_char(date_trunc('month', s.covered_until), 'YYYY-MM'), 'churned', l.currency, count(*)::int, COALESCE(sum(l.mrr), 0)::bigint
         FROM subs s JOIN lasts l USING (purchase_token), start WHERE s.covered_until < now() AND s.covered_until >= start.at GROUP BY 1, 2, 3`,
        [months],
      ),
      // What was charged each month, and what was refunded (in the month of the refund).
      this.db.query(
        `WITH start AS (SELECT date_trunc('month', now()) - make_interval(months => $1 - 1) AS at)
         SELECT to_char(date_trunc('month', charged_at), 'YYYY-MM') AS month, kind, currency, count(*)::int AS orders,
                COALESCE(sum(amount_micros), 0)::bigint AS micros
         FROM payments, start WHERE charged_at >= start.at GROUP BY 1, 2, 3
         UNION ALL
         SELECT to_char(date_trunc('month', refunded_at), 'YYYY-MM'), 'refund', currency, count(*)::int, COALESCE(sum(amount_micros), 0)::bigint
         FROM payments, start WHERE refunded_at >= start.at GROUP BY 1, 2, 3`,
        [months],
      ),
      // Monthly active users (logged water at least once that month) and sign-ups.
      this.db.query(
        `SELECT to_char(m, 'YYYY-MM') AS month,
                (SELECT count(*) FROM users WHERE created_at >= m AND created_at < m + interval '1 month')::int AS new_users,
                (SELECT count(DISTINCT user_id) FROM daily_totals
                 WHERE total_ml > 0 AND day >= m::date AND day < (m + interval '1 month')::date)::int AS mau
         FROM generate_series(date_trunc('month', now()) - make_interval(months => $1 - 1), date_trunc('month', now()), interval '1 month') m`,
        [months],
      ),
      this.db.query(
        `SELECT
           (SELECT count(*) FROM users)::int AS users,
           (SELECT count(*) FROM subscriptions WHERE in_trial AND state = ANY($1) AND (expires_at IS NULL OR expires_at > now()))::int AS trials,
           (SELECT count(DISTINCT user_id) FROM promo_entitlements WHERE revoked_at IS NULL AND expires_at > now())::int AS promo,
           (SELECT count(DISTINCT user_id) FROM payments WHERE kind = 'subscription')::int AS ever_subscribed,
           (SELECT count(DISTINCT user_id) FROM payments)::int AS ever_paid,
           (SELECT count(*) FROM payments WHERE amount_micros IS NULL)::int AS unpriced_orders`,
        [ENTITLED_STATES],
      ),
      // Free trials that have had time to end (started 15 to 120 days ago): how many turned into a payment.
      this.db.query(
        `SELECT count(*)::int AS trials,
                count(*) FILTER (WHERE EXISTS (SELECT 1 FROM payments p WHERE p.purchase_token = s.purchase_token))::int AS converted
         FROM subscriptions s
         WHERE s.offer ILIKE '%trial%' AND s.created_at BETWEEN now() - interval '120 days' AND now() - interval '15 days'`,
      ),
      this.cohorts(),
    ]);

    const money = (m: Amounts): Money => this.money(m, rates);
    const labels = users.rows.map((r) => r.month as string);
    const blank = () => ({ mrr: new Map() as Amounts, paying: 0, newSubs: 0, churnedSubs: 0, newMrr: new Map() as Amounts, churnedMrr: new Map() as Amounts, subs: new Map() as Amounts, packs: new Map() as Amounts, refunds: new Map() as Amounts, unpriced: 0 });
    const acc = new Map(labels.map((l) => [l, blank()]));
    for (const r of coverage.rows) {
      const a = acc.get(r.month);
      if (!a) continue;
      add(a.mrr, r.currency, Number(r.mrr));
      a.paying += r.paying;
      a.unpriced += r.unpriced;
    }
    for (const r of movements.rows) {
      const a = acc.get(r.month);
      if (!a) continue;
      if (r.kind === 'new') {
        a.newSubs += r.n;
        add(a.newMrr, r.currency, Number(r.mrr));
      } else {
        a.churnedSubs += r.n;
        add(a.churnedMrr, r.currency, Number(r.mrr));
      }
    }
    for (const r of revenue.rows) {
      const a = acc.get(r.month);
      if (!a) continue;
      add(r.kind === 'subscription' ? a.subs : r.kind === 'pack' ? a.packs : a.refunds, r.currency, Number(r.micros));
    }

    let previousPaying: number | null = null;
    const rows: MonthRow[] = users.rows.map((u) => {
      const a = acc.get(u.month)!;
      const gross = sum(a.subs, a.packs);
      const net = minus(gross, a.refunds);
      const row: MonthRow = {
        month: u.month,
        mrr: money(a.mrr),
        arr: money(scale(a.mrr, 12)),
        paying: a.paying,
        newSubs: a.newSubs,
        churnedSubs: a.churnedSubs,
        newMrr: money(a.newMrr),
        churnedMrr: money(a.churnedMrr),
        subscriptionRevenue: money(a.subs),
        packRevenue: money(a.packs),
        grossRevenue: money(gross),
        refunds: money(a.refunds),
        netRevenue: money(net),
        afterFee: money(scale(net, 1 - GOOGLE_FEE)),
        churnRate: previousPaying === null ? null : pct(a.churnedSubs, previousPaying),
        mau: u.mau,
        newUsers: u.new_users,
        payingShare: pct(a.paying, u.mau),
      };
      previousPaying = a.paying;
      return row;
    });

    const current = rows[rows.length - 1];
    const currentAcc = acc.get(current.month)!;
    // Average churn over the last three full months; LTV = revenue per paying subscriber a month / churn.
    const full = rows.slice(-4, -1).filter((r) => r.churnRate !== null);
    const churn = full.length ? Math.round((full.reduce((s, r) => s + r.churnRate!, 0) / full.length) * 10) / 10 : null;
    const arppu = current.paying ? scale(currentAcc.mrr, 1 / current.paying) : new Map();
    const ltv = churn ? scale(arppu, 100 / churn) : null;
    const last12 = rows.slice(-12);
    const n = now.rows[0];
    const t = trials.rows[0];

    return {
      generatedAt: new Date().toISOString(),
      googleFee: GOOGLE_FEE,
      rates: Object.fromEntries([...rates].map(([c, r]) => [c, r.rate])),
      ratesUpdatedAt: Object.fromEntries([...rates].map(([c, r]) => [c, r.updatedAt])),
      currencies: [...new Set(rows.flatMap((r) => Object.keys(r.grossRevenue.byCurrency).concat(Object.keys(r.mrr.byCurrency))))],
      now: {
        mrr: current.mrr,
        arr: current.arr,
        paying: current.paying,
        trials: n.trials,
        promoPremium: n.promo,
        arppu: money(arppu),
        churnRate: churn,
        ltv: ltv ? money(ltv) : null,
        revenueLast12Months: money(sum(...last12.map((r) => toAmounts(r.netRevenue)))),
        users: n.users,
        mau: current.mau,
        payingShare: current.payingShare,
        everSubscribed: n.ever_subscribed,
        everPaid: n.ever_paid,
        trialConversion: { trials: t.trials, converted: t.converted, rate: pct(t.converted, t.trials) },
        unpricedOrders: n.unpriced_orders,
      },
      months: rows,
      cohorts,
    };
  }

  /** Of the people who joined each month, the share who logged water in each later month (%). */
  private async cohorts() {
    const [sizes, active] = await Promise.all([
      this.db.query(
        `SELECT to_char(date_trunc('month', created_at), 'YYYY-MM') AS cohort, count(*)::int AS size
         FROM users WHERE created_at >= date_trunc('month', now()) - interval '11 months' GROUP BY 1 ORDER BY 1`,
      ),
      this.db.query(
        `WITH c AS (SELECT id, date_trunc('month', created_at) AS cohort FROM users WHERE created_at >= date_trunc('month', now()) - interval '11 months'),
         a AS (
           SELECT DISTINCT d.user_id, date_trunc('month', d.day::timestamp) AS m
           FROM daily_totals d JOIN c ON c.id = d.user_id WHERE d.total_ml > 0
         )
         SELECT to_char(c.cohort, 'YYYY-MM') AS cohort,
                ((extract(year FROM a.m) - extract(year FROM c.cohort)) * 12 + extract(month FROM a.m) - extract(month FROM c.cohort))::int AS k,
                count(*)::int AS n
         FROM c JOIN a ON a.user_id = c.id AND a.m >= c.cohort GROUP BY 1, 2`,
      ),
    ]);
    return sizes.rows.map((s) => {
      const byK = new Map(active.rows.filter((a) => a.cohort === s.cohort).map((a) => [a.k as number, a.n as number]));
      const span = monthsBetween(s.cohort, new Date().toISOString().slice(0, 7));
      return {
        cohort: s.cohort,
        size: s.size,
        retained: Array.from({ length: span + 1 }, (_, k) => pct(byK.get(k) ?? 0, s.size)),
      };
    });
  }

  private async rates() {
    const { rows } = await this.db.query('SELECT currency, usd_rate, updated_at FROM fx_rates');
    return new Map(rows.map((r) => [r.currency as string, { rate: Number(r.usd_rate), updatedAt: r.updated_at as string }]));
  }

  private money(m: Amounts, rates: Map<string, { rate: number }>): Money {
    let usd = 0;
    let complete = true;
    for (const [c, v] of m) {
      if (!v) continue;
      const r = c === 'USD' ? 1 : rates.get(c)?.rate;
      if (r === undefined) complete = false;
      else usd += v * r;
    }
    return { byCurrency: Object.fromEntries([...m].filter(([, v]) => v !== 0)), usd: complete ? Math.round(usd) : null };
  }

  async setRate(currency: string, usdRate: number | null, reason: string, admin: AdminUser) {
    const code = currency.trim().toUpperCase();
    if (!/^[A-Z]{3}$/.test(code) || code === 'USD') throw new BadRequestException('Use a 3-letter currency code other than USD');
    if (usdRate === null) {
      await this.db.query('DELETE FROM fx_rates WHERE currency = $1', [code]);
    } else {
      if (!(usdRate > 0) || usdRate > 10_000) throw new BadRequestException('The rate is how many US dollars one unit is worth, above 0');
      await this.db.query(
        `INSERT INTO fx_rates (currency, usd_rate, updated_by, updated_at) VALUES ($1, $2, $3, now())
         ON CONFLICT (currency) DO UPDATE SET usd_rate = EXCLUDED.usd_rate, updated_by = EXCLUDED.updated_by, updated_at = now()`,
        [code, usdRate, admin.id],
      );
    }
    await this.audit.record({ adminId: admin.id, action: 'revenue.fx-rate', target: `currency:${code}`, reason, after: { usdRate } });
    return Object.fromEntries([...(await this.rates())].map(([c, r]) => [c, r.rate]));
  }

  /** One row per month and currency, in currency units, for spreadsheets and due diligence. */
  async monthlyCsv(months = 24) {
    const r = await this.report(months);
    const header = [
      'month', 'currency', 'mrr', 'arr', 'subscription_revenue', 'pack_revenue', 'gross_revenue', 'refunds', 'net_revenue',
      'est_after_google_fee', 'new_mrr', 'churned_mrr', 'paying_subscribers', 'new_subscribers', 'ended_subscribers',
      'churn_rate_pct', 'monthly_active_users', 'new_users',
    ];
    const lines = [header.join(',')];
    const currencies = r.currencies.length ? r.currencies : [UNKNOWN];
    for (const m of r.months) {
      const sets: [string, (x: Money) => number | null][] = currencies.map((c) => [c, (x: Money) => x.byCurrency[c] ?? 0]);
      if (currencies.length > 1 || (currencies[0] !== 'USD' && Object.keys(r.rates).length)) sets.push(['USD (converted)', (x: Money) => x.usd]);
      for (const [label, pick] of sets) {
        const v = (x: Money) => units(pick(x));
        lines.push(
          [
            m.month, label, v(m.mrr), v(m.arr), v(m.subscriptionRevenue), v(m.packRevenue), v(m.grossRevenue), v(m.refunds), v(m.netRevenue),
            v(m.afterFee), v(m.newMrr), v(m.churnedMrr), m.paying, m.newSubs, m.churnedSubs, m.churnRate ?? '', m.mau, m.newUsers,
          ].map(csv).join(','),
        );
      }
    }
    return lines.join('\n') + '\n';
  }

  /** The whole payments ledger. User IDs are the app's internal IDs (no names or emails). */
  async paymentsCsv() {
    const { rows } = await this.db.query(
      `SELECT order_id, charged_at, kind, product_id, plan, period_months, amount_micros, currency, country, refunded_at, user_id
       FROM payments ORDER BY charged_at`,
    );
    const lines = ['order_id,charged_at,kind,product_id,plan,period_months,amount,currency,country,refunded_at,user_id'];
    for (const p of rows) {
      lines.push(
        [
          p.order_id, iso(p.charged_at), p.kind, p.product_id, p.plan, p.period_months,
          p.amount_micros == null ? '' : units(Number(p.amount_micros)), p.currency, p.country, iso(p.refunded_at), p.user_id,
        ].map(csv).join(','),
      );
    }
    return lines.join('\n') + '\n';
  }
}

function toAmounts(m: Money): Amounts {
  return new Map(Object.entries(m.byCurrency));
}

function monthsBetween(from: string, to: string) {
  const [fy, fm] = from.split('-').map(Number);
  const [ty, tm] = to.split('-').map(Number);
  return Math.max(0, (ty - fy) * 12 + tm - fm);
}

const units = (micros: number | null) => (micros == null ? '' : (micros / 1e6).toFixed(2));
const iso = (d: Date | string | null) => (d ? new Date(d).toISOString() : '');

function csv(v: unknown) {
  const raw = v == null ? '' : String(v);
  // A spreadsheet would run a text cell starting with = + - @ as a formula; numbers stay numbers.
  const s = /^[=+\-@\t\r]/.test(raw) && !/^-?\d+(\.\d+)?$/.test(raw) ? `'${raw}` : raw;
  return /[",\n\r]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
}
