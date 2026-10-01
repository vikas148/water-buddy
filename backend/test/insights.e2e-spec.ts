import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { Pool } from 'pg';
import request from 'supertest';
import { AppModule } from '../src/app.module';
import { configureApp } from '../src/app.setup';
import { PG_POOL } from '../src/infra/database/database.module';
import { AccountAdmin, TokenVerifier } from '../src/infra/firebase/token-verifier';
import { REDIS } from '../src/infra/redis/redis.module';
import { PlayApi, PlayProductPurchase, PlaySubscription } from '../src/modules/billing/play-api';
import { PushSender } from '../src/modules/notifications/push';

class FakeVerifier extends TokenVerifier {
  async verify(token: string) {
    if (!token.startsWith('token-')) throw new Error('invalid token');
    const name = token.slice('token-'.length);
    return { uid: name, email: `${name}@example.com`, emailVerified: true };
  }
}

const inDays = (d: number) => new Date(Date.now() + d * 86_400_000);

class FakePlay extends PlayApi {
  subs = new Map<string, PlaySubscription>();
  products = new Map<string, PlayProductPurchase>();
  down = false;

  set(token: string, over: Partial<PlaySubscription> = {}) {
    this.subs.set(token, {
      state: 'active',
      productId: 'premium',
      basePlanId: 'monthly',
      offerId: null,
      expiresAt: inDays(30),
      autoRenew: true,
      acknowledged: true,
      inTrial: false,
      latestOrderId: `GPA.${token}`,
      linkedPurchaseToken: null,
      startedAt: new Date(),
      ...over,
    });
  }

  async getSubscription(token: string) {
    if (this.down) throw new Error('Play is down');
    const s = this.subs.get(token);
    if (!s) throw new Error('not found');
    return s;
  }

  async acknowledge() {}

  async getProductPurchase(_productId: string, token: string) {
    const p = this.products.get(token);
    if (!p) throw new Error('not found');
    return p;
  }

  async consumeProduct() {}
}

describe('admin insights: payments ledger, revenue, server logs, support tools (e2e)', () => {
  let app: INestApplication;
  let db: Pool;
  const play = new FakePlay();

  beforeAll(async () => {
    process.env.RTDN_TOKEN = 'rtdn-secret';
    const moduleRef = await Test.createTestingModule({ imports: [AppModule] })
      .overrideProvider(TokenVerifier)
      .useValue(new FakeVerifier())
      .overrideProvider(AccountAdmin)
      .useValue({ revokeSessions: async () => undefined, deleteAccount: async () => undefined })
      .overrideProvider(PushSender)
      .useValue({ send: async () => [] })
      .overrideProvider(PlayApi)
      .useValue(play)
      .overrideProvider(REDIS)
      .useValue({ quit: async () => undefined })
      .compile();
    app = configureApp(moduleRef.createNestApplication());
    await app.init();
    db = app.get(PG_POOL);
  });

  afterAll(() => app.close());

  beforeEach(async () => {
    await db.query(
      `TRUNCATE users, subscriptions, billing_events, promo_entitlements, wallet_txns, user_pets, audit_log, admin_users,
                payments, product_purchases, fx_rates, server_logs, api_stats, daily_totals, drink_logs CASCADE`,
    );
    await db.query(
      "INSERT INTO admin_users (email, role) VALUES ('boss@example.com', 'admin'), ('helper@example.com', 'support'), ('analyst@example.com', 'analyst')",
    );
    play.subs.clear();
    play.products.clear();
    play.down = false;
  });

  const as = (who: string) => ({ Authorization: `Bearer token-${who}` });
  const http = () => request(app.getHttpServer());
  const user = async (uid: string) => {
    await http().get('/v1/me').set(as(uid)).expect(200);
    return (await db.query('SELECT id FROM users WHERE firebase_uid = $1', [uid])).rows[0].id as string;
  };
  const verify = (uid: string, token: string) =>
    http().post('/v1/billing/verify').set(as(uid)).send({ productId: 'premium', purchaseToken: token, priceMicros: 99_000_000, currency: 'INR' });
  const rtdn = (payload: object) =>
    http()
      .post('/v1/billing/rtdn')
      .query({ token: 'rtdn-secret' })
      .send({ message: { data: Buffer.from(JSON.stringify({ packageName: 'com.waterbuddy', ...payload })).toString('base64') } });
  const ledger = async () => (await db.query('SELECT order_id, kind, amount_micros, period_months, refunded_at FROM payments ORDER BY created_at, order_id')).rows;
  const act = (who: string, id: string, action: string, amount?: number) =>
    http().post(`/admin/users/${id}/actions`).set(as(who)).send({ action, reason: 'support ticket', amount });

  describe('payments ledger', () => {
    it('records each charge once: first payment, renewals and packs, but not free trials; refunds are marked', async () => {
      await user('ana');
      play.set('sub-aaaaaaaa');
      await verify('ana', 'sub-aaaaaaaa').expect(200);
      await verify('ana', 'sub-aaaaaaaa').expect(200);
      expect(await ledger()).toEqual([{ order_id: 'GPA.sub-aaaaaaaa', kind: 'subscription', amount_micros: '99000000', period_months: 1, refunded_at: null }]);

      // A renewal brings a new order ID. This one is noticed 10 days late (it renewed until 20 days from now).
      play.set('sub-aaaaaaaa', { latestOrderId: 'GPA.sub-aaaaaaaa..0', expiresAt: inDays(20) });
      await rtdn({ subscriptionNotification: { notificationType: 2, purchaseToken: 'sub-aaaaaaaa', subscriptionId: 'premium' } }).expect(200);
      expect((await ledger()).map((p) => p.order_id)).toEqual(['GPA.sub-aaaaaaaa', 'GPA.sub-aaaaaaaa..0']);
      // It still counts from when it was charged: the month that ends when the subscription does.
      const renewal = (await db.query("SELECT charged_at FROM payments WHERE order_id = 'GPA.sub-aaaaaaaa..0'")).rows[0].charged_at as Date;
      expect(Math.abs(renewal.getTime() - inDays(-10).getTime())).toBeLessThan(2 * 86_400_000);

      play.set('sub-trialtrial', { inTrial: true, offerId: 'trial7' });
      await verify('ana', 'sub-trialtrial').expect(200);
      expect(await ledger()).toHaveLength(2);

      play.products.set('pack-11111111', { state: 'purchased', consumed: false, orderId: 'GPA.pack-11111111', quantity: 1 });
      await http().post('/v1/billing/verify-product').set(as('ana')).send({ productId: 'droplets_500', purchaseToken: 'pack-11111111', priceMicros: 49_000_000, currency: 'INR' }).expect(200);
      expect((await ledger()).map((p) => p.kind)).toEqual(['subscription', 'subscription', 'pack']);

      await rtdn({ voidedPurchaseNotification: { purchaseToken: 'sub-aaaaaaaa', orderId: 'GPA.sub-aaaaaaaa..0' } }).expect(200);
      expect((await ledger()).filter((p) => p.refunded_at).map((p) => p.order_id)).toEqual(['GPA.sub-aaaaaaaa..0']);
    });
  });

  describe('revenue', () => {
    /** A charge straight into the ledger, [ago] before now. */
    const charge = (order: string, token: string, ago: string, amount: number, months: number | null, extra = '') =>
      db.query(
        `INSERT INTO payments (order_id, user_id, purchase_token, kind, product_id, plan, period_months, amount_micros, currency, charged_at, refunded_at)
         VALUES ($1, gen_random_uuid(), $2, $3, $4, $5, $6, $7, 'INR', now() - $8::interval, ${extra || 'NULL'})`,
        [order, token, months ? 'subscription' : 'pack', months ? 'premium' : 'droplets_500', months === 12 ? 'yearly' : months ? 'monthly' : null, months, amount * 1e6, ago],
      );

    beforeEach(async () => {
      // A: monthly, renewed every month, paid an hour ago. B: yearly, 40 days ago. C: monthly, stopped
      // renewing (its month ran out 40 days ago). D: refunded. Plus a Droplet pack.
      for (const [i, ago] of ['3 months', '2 months', '1 month', '1 hour'].entries()) await charge(`A${i}`, 'A', ago, 100, 1);
      await charge('B0', 'B', '40 days', 1200, 12);
      await charge('C0', 'C', '70 days', 100, 1);
      await charge('D0', 'D', '10 days', 100, 1, 'now()');
      await charge('P0', 'P', '2 days', 50, null);
    });

    it('works out MRR, ARR, churn and revenue from the ledger', async () => {
      const ana = await user('ana');
      await db.query("INSERT INTO daily_totals (user_id, day, total_ml, goal_ml, met) VALUES ($1, current_date, 500, 2000, false)", [ana]);
      await http().get('/admin/revenue').set(as('helper')).expect(403);
      const r = (await http().get('/admin/revenue').set(as('analyst')).expect(200)).body;

      // A (100 a month) + B (1200 a year = 100 a month); C has ended and D was refunded.
      expect(r.now.mrr).toEqual({ byCurrency: { INR: 200_000_000 }, usd: null });
      expect(r.now.arr.byCurrency).toEqual({ INR: 2_400_000_000 });
      expect(r.now.paying).toBe(2);
      expect(r.now.arppu.byCurrency).toEqual({ INR: 100_000_000 });
      // Charged 1850, refunded 100.
      expect(r.now.revenueLast12Months.byCurrency).toEqual({ INR: 1_750_000_000 });
      expect(r.months.reduce((n: number, m: { newSubs: number }) => n + m.newSubs, 0)).toBe(3);
      expect(r.months.reduce((n: number, m: { churnedSubs: number }) => n + m.churnedSubs, 0)).toBe(1);
      expect(r.months.at(-1).mau).toBe(1);
      expect(r.cohorts.at(-1)).toMatchObject({ size: 1, retained: [100] });

      // With an exchange rate, totals also come in US dollars.
      await http().put('/admin/revenue/rates').set(as('analyst')).send({ currency: 'INR', usdRate: 0.012, reason: 'rate check' }).expect(403);
      await http().put('/admin/revenue/rates').set(as('boss')).send({ currency: 'inr', usdRate: 0.012, reason: 'rate check' }).expect(200);
      const withUsd = (await http().get('/admin/revenue').set(as('boss')).expect(200)).body;
      expect(withUsd.now.mrr.usd).toBe(2_400_000);
      expect(withUsd.rates).toEqual({ INR: 0.012 });
    });

    it('exports the months and the ledger as CSV', async () => {
      const monthly = await http().get('/admin/revenue/monthly.csv').set(as('analyst')).expect(200);
      expect(monthly.headers['content-type']).toContain('text/csv');
      const lines = monthly.text.trim().split('\n');
      expect(lines[0]).toMatch(/^month,currency,mrr,arr,/);
      expect(lines.at(-1)).toMatch(new RegExp(`^${new Date().toISOString().slice(0, 7)},INR,200.00,2400.00,`));

      const ledgerCsv = (await http().get('/admin/revenue/payments.csv').set(as('boss')).expect(200)).text.trim().split('\n');
      expect(ledgerCsv).toHaveLength(9);
      expect(ledgerCsv[0]).toBe('order_id,charged_at,kind,product_id,plan,period_months,amount,currency,country,refunded_at,user_id');
    });
  });

  describe('server logs', () => {
    it('keeps failed requests and server warnings, without query strings, for support', async () => {
      const bob = await user('bob');
      await http().post('/v1/pets/nope/adopt').set(as('bob')).expect(404);
      await http().post('/v1/billing/verify').set(as('bob')).send({}).expect(400);
      play.down = true;
      await verify('bob', 'sub-bbbbbbbb').expect(502);
      await http().post('/v1/billing/rtdn').query({ token: 'guess-secret' }).send({}).expect(403);
      await http().get('/wp-admin').expect(404);

      await http().get('/admin/logs').set(as('analyst')).expect(403);
      const logs = (await http().get('/admin/logs').set(as('helper')).expect(200)).body as Record<string, unknown>[];
      expect(logs.find((l) => l.route === '/v1/pets/:slug/adopt')).toMatchObject({
        level: 'warn',
        source: 'request',
        userId: bob,
        status: 404,
        path: '/v1/pets/nope/adopt',
        message: 'No such buddy',
      });
      expect(logs.find((l) => l.route === '/v1/billing/verify' && l.status === 502)).toMatchObject({ level: 'error', userId: bob });
      expect(logs.find((l) => l.source === 'BillingService')).toMatchObject({ level: 'error', message: expect.stringContaining('Play lookup failed') });
      expect(JSON.stringify(logs)).not.toContain('guess-secret');
      expect(logs.some((l) => String(l.path).includes('wp-admin'))).toBe(false);

      const mine = (await http().get('/admin/logs').query({ userId: bob, level: 'warn' }).set(as('helper')).expect(200)).body;
      expect(mine.map((l: { status: number }) => l.status).sort()).toEqual([400, 404]);

      const summary = (await http().get('/admin/logs/summary').set(as('boss')).expect(200)).body;
      expect(summary.err4xx).toBeGreaterThanOrEqual(3);
      expect(summary.err5xx).toBeGreaterThanOrEqual(1);
      expect(summary.routes.map((r: { route: string }) => r.route)).toEqual(expect.arrayContaining(['/v1/pets/:slug/adopt', '(no route)']));
      expect(summary.sources).toEqual(expect.arrayContaining([expect.objectContaining({ source: 'BillingService', level: 'error' })]));
    });
  });

  describe('support tools', () => {
    it('detailed logging, the activity timeline, order search, re-checking Play and Droplets', async () => {
      const cara = await user('cara');
      play.set('sub-cccccccc', { latestOrderId: 'GPA.1234-5678' });
      await verify('cara', 'sub-cccccccc').expect(200);
      await db.query("INSERT INTO drink_logs (id, user_id, amount_ml, logged_at) VALUES (gen_random_uuid(), $1, 250, now() - interval '1 hour')", [cara]);

      // Detailed logging records every request from them while it's on.
      await act('helper', cara, 'debug-on', 100).expect(400);
      expect((await act('helper', cara, 'debug-on', 24).expect(200)).body.debugUntil).toBeTruthy();
      await http().get('/v1/me').set(as('cara')).expect(200);
      await act('helper', cara, 'debug-off').expect(200);
      await http().get('/v1/me').set(as('cara')).expect(200);
      const info = (await http().get(`/admin/users/${cara}/logs`).query({ level: 'info' }).set(as('helper')).expect(200)).body;
      expect(info.map((l: { route: string }) => l.route)).toEqual(['/v1/me']);

      // Found by the order number on their Google Play receipt, renewals included.
      const found = (await http().get('/admin/users').query({ q: 'gpa.1234-5678..0' }).set(as('helper')).expect(200)).body;
      expect(found.users).toEqual([]);
      expect((await http().get('/admin/users').query({ q: 'gpa.1234' }).set(as('helper')).expect(200)).body.users.map((u: { id: string }) => u.id)).toEqual([cara]);

      const timeline = (await http().get(`/admin/users/${cara}/activity`).set(as('helper')).expect(200)).body;
      const titles = timeline.items.map((i: { title: string }) => i.title);
      expect(titles).toEqual(expect.arrayContaining(['Logged 250 ml', 'Paid for Premium monthly', 'Support: debug-on', 'Joined']));
      const payments = (await http().get(`/admin/users/${cara}/activity`).query({ kinds: 'payment' }).set(as('helper')).expect(200)).body.items;
      expect(payments).toEqual([expect.objectContaining({ kind: 'payment', detail: 'GPA.1234-5678 · 99.00 INR' })]);

      // Re-check with Google Play picks up a cancellation straight away.
      play.set('sub-cccccccc', { latestOrderId: 'GPA.1234-5678', state: 'canceled', autoRenew: false });
      const rechecked = (await act('helper', cara, 'recheck-premium').expect(200)).body;
      expect(rechecked.billing.subscriptions[0].state).toBe('canceled');
      expect(rechecked.billing.paid).toEqual({ INR: 99_000_000 });

      await act('helper', cara, 'grant-droplets', 10).expect(200);
      await act('helper', cara, 'take-droplets', 1000).expect(400);
      const before = (await http().get(`/admin/users/${cara}`).set(as('helper')).expect(200)).body.droplets;
      expect((await act('helper', cara, 'take-droplets', 5).expect(200)).body.droplets).toBe(before - 5);

      await act('helper', cara, 'grant-premium', 3651).expect(400);
      await act('helper', cara, 'grant-premium', 3650).expect(200);
    });
  });
});
