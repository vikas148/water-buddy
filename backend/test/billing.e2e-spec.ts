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

/** What Google Play would say about each purchase token. */
class FakePlay extends PlayApi {
  subs = new Map<string, PlaySubscription>();
  acknowledged: string[] = [];
  down = false;

  set(token: string, over: Partial<PlaySubscription> = {}) {
    this.subs.set(token, {
      state: 'active',
      productId: 'premium',
      basePlanId: 'monthly',
      offerId: null,
      expiresAt: inDays(30),
      autoRenew: true,
      acknowledged: false,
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

  async acknowledge(_productId: string, token: string) {
    this.acknowledged.push(token);
    const s = this.subs.get(token);
    if (s) s.acknowledged = true;
  }

  products = new Map<string, PlayProductPurchase>();
  consumed: string[] = [];

  setProduct(token: string, over: Partial<PlayProductPurchase> = {}) {
    this.products.set(token, { state: 'purchased', consumed: false, orderId: `GPA.${token}`, quantity: 1, ...over });
  }

  async getProductPurchase(_productId: string, token: string) {
    if (this.down) throw new Error('Play is down');
    const p = this.products.get(token);
    if (!p) throw new Error('not found');
    return p;
  }

  async consumeProduct(_productId: string, token: string) {
    this.consumed.push(token);
    const p = this.products.get(token);
    if (p) p.consumed = true;
  }
}

describe('v1.2 Premium: Play purchases, notifications, promos, experiments (e2e)', () => {
  let app: INestApplication;
  let db: Pool;
  const play = new FakePlay();

  beforeAll(async () => {
    process.env.RTDN_TOKEN = 'rtdn-secret';
    process.env.CRON_TOKEN = 'cron-secret';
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
      'TRUNCATE users, subscriptions, billing_events, promo_entitlements, experiment_assignments, wallet_txns, user_pets, audit_log, admin_users CASCADE',
    );
    await db.query("INSERT INTO admin_users (email, role) VALUES ('boss@example.com', 'admin'), ('helper@example.com', 'support'), ('analyst@example.com', 'analyst')");
    // Truncating admin_users cascades to experiments (they reference their last editor).
    await db.query(
      `INSERT INTO experiments (key, variants) VALUES ('paywall_plan', '[{"key": "yearly", "weight": 50}, {"key": "monthly", "weight": 50}]')
       ON CONFLICT (key) DO UPDATE SET active = false, variants = EXCLUDED.variants, started_at = NULL, ended_at = NULL`,
    );
    await db.query('TRUNCATE product_purchases');
    play.subs.clear();
    play.acknowledged = [];
    play.products.clear();
    play.consumed = [];
    play.down = false;
  });

  const as = (who: string) => ({ Authorization: `Bearer token-${who}` });
  const http = () => request(app.getHttpServer());
  const user = async (uid: string) => {
    await http().get('/v1/me').set(as(uid)).expect(200);
    return (await db.query('SELECT id FROM users WHERE firebase_uid = $1', [uid])).rows[0].id as string;
  };
  const verify = (uid: string, token: string, productId = 'premium') =>
    http().post('/v1/billing/verify').set(as(uid)).send({ productId, purchaseToken: token, priceMicros: 79_000_000, currency: 'INR' });
  const premium = async (uid: string) => (await http().get('/v1/billing/entitlement').set(as(uid)).expect(200)).body;
  const rtdn = (payload: object, token = 'rtdn-secret') =>
    http()
      .post('/v1/billing/rtdn')
      .query({ token })
      .send({ message: { data: Buffer.from(JSON.stringify({ packageName: 'com.waterbuddy', ...payload })).toString('base64') } });

  it('verifies a purchase with Play, grants Premium and acknowledges it', async () => {
    await user('ana');
    expect((await premium('ana')).premium).toBe(false);
    play.set('token-aaaaaaaa');
    const res = await verify('ana', 'token-aaaaaaaa').expect(200);
    expect(res.body).toMatchObject({ premium: true, source: 'play', plan: 'monthly', state: 'active', autoRenew: true });
    expect(play.acknowledged).toEqual(['token-aaaaaaaa']);
    const row = (await db.query('SELECT acknowledged, price_micros, currency FROM subscriptions')).rows[0];
    expect(row).toMatchObject({ acknowledged: true, price_micros: '79000000', currency: 'INR' });
    // Premium also comes with the app config, so it follows the account across phones.
    expect((await http().get('/v1/config').set(as('ana')).expect(200)).body.premium.premium).toBe(true);
  });

  it('rejects other products, and says so when Play is unreachable', async () => {
    await user('ana');
    play.set('token-bbbbbbbb', { productId: 'coins' });
    await verify('ana', 'token-bbbbbbbb', 'coins').expect(400);
    play.down = true;
    await verify('ana', 'token-cccccccc').expect(502);
  });

  it('moves a restored purchase to the new account, and replaces upgraded ones', async () => {
    await user('old-phone');
    await user('new-phone');
    play.set('token-dddddddd');
    await verify('old-phone', 'token-dddddddd').expect(200);
    await verify('new-phone', 'token-dddddddd').expect(200);
    expect((await premium('old-phone')).premium).toBe(false);
    expect((await premium('new-phone')).premium).toBe(true);
    expect((await db.query("SELECT event_type FROM billing_events ORDER BY id")).rows.map((r) => r.event_type)).toEqual(['verified', 'transferred']);

    play.set('token-eeeeeeee', { basePlanId: 'yearly', linkedPurchaseToken: 'token-dddddddd', expiresAt: inDays(365) });
    await verify('new-phone', 'token-eeeeeeee').expect(200);
    expect((await db.query("SELECT state FROM subscriptions WHERE purchase_token = 'token-dddddddd'")).rows[0].state).toBe('replaced');
    expect((await premium('new-phone')).plan).toBe('yearly');
  });

  it("follows Play's notifications: cancel keeps Premium until it ends, expiry and refunds end it", async () => {
    await user('ana');
    play.set('token-ffffffff');
    await verify('ana', 'token-ffffffff').expect(200);

    await rtdn({ subscriptionNotification: { notificationType: 3, purchaseToken: 'token-ffffffff', subscriptionId: 'premium' } }, 'wrong').expect(403);
    play.set('token-ffffffff', { state: 'canceled', autoRenew: false, acknowledged: true });
    await rtdn({ subscriptionNotification: { notificationType: 3, purchaseToken: 'token-ffffffff', subscriptionId: 'premium' } }).expect(200);
    expect(await premium('ana')).toMatchObject({ premium: true, state: 'canceled', autoRenew: false });

    play.set('token-ffffffff', { state: 'expired', expiresAt: inDays(-1), acknowledged: true });
    await rtdn({ subscriptionNotification: { notificationType: 13, purchaseToken: 'token-ffffffff', subscriptionId: 'premium' } }).expect(200);
    expect((await premium('ana')).premium).toBe(false);

    play.set('token-gggggggg');
    await verify('ana', 'token-gggggggg').expect(200);
    await rtdn({ voidedPurchaseNotification: { purchaseToken: 'token-gggggggg', orderId: 'GPA.1' } }).expect(200);
    expect((await premium('ana')).premium).toBe(false);
    const events = (await db.query("SELECT event_type FROM billing_events WHERE user_id IS NOT NULL ORDER BY id")).rows.map((r) => r.event_type);
    expect(events).toEqual(['verified', 'canceled', 'expired', 'verified', 'refunded']);
  });

  it('keeps notifications for purchases the app has not reported yet', async () => {
    await rtdn({ subscriptionNotification: { notificationType: 4, purchaseToken: 'token-unknown1', subscriptionId: 'premium' } }).expect(200);
    await rtdn({ testNotification: { version: '1.0' } }).expect(200);
    expect((await db.query('SELECT event_type, user_id FROM billing_events ORDER BY id')).rows).toEqual([
      { event_type: 'purchased', user_id: null },
      { event_type: 'test', user_id: null },
    ]);
  });

  it('the nightly check catches missed renewals and acknowledges', async () => {
    await user('ana');
    play.set('token-hhhhhhhh', { expiresAt: inDays(1) });
    await verify('ana', 'token-hhhhhhhh').expect(200);
    await db.query("UPDATE subscriptions SET expires_at = now() - interval '1 hour'"); // renewal notification was lost
    play.set('token-hhhhhhhh', { expiresAt: inDays(30), acknowledged: true });
    await http().post('/v1/billing/reconcile').expect(403);
    expect((await http().post('/v1/billing/reconcile').set('X-Cron-Token', 'cron-secret').expect(200)).body).toEqual({ checked: 1, updated: 1 });
    expect((await premium('ana')).premium).toBe(true);
  });

  it('support can give and take back promo Premium; it unlocks premium buddies', async () => {
    const ana = await user('ana');
    await db.query("UPDATE pets SET premium_only = true WHERE slug = 'koi'");
    try {
      await http().post('/v1/pets/koi/adopt').set(as('ana')).expect(403);
      await http().post(`/admin/users/${ana}/actions`).set(as('helper')).send({ action: 'grant-premium', amount: 30, reason: 'app store feature' }).expect(200);
      expect(await premium('ana')).toMatchObject({ premium: true, source: 'promo' });
      await http().post(`/admin/users/${ana}/actions`).set(as('helper')).send({ action: 'grant-droplets', amount: 500, reason: 'test' }).expect(200);
      await http().post('/v1/pets/koi/adopt').set(as('ana')).expect(200);
      const detail = (await http().get(`/admin/users/${ana}`).set(as('helper')).expect(200)).body;
      expect(detail.billing.entitlement.source).toBe('promo');
      expect(detail.billing.promos[0]).toMatchObject({ reason: 'app store feature', granted_by: 'helper@example.com' });
      await http().post(`/admin/users/${ana}/actions`).set(as('helper')).send({ action: 'revoke-premium', reason: 'ended' }).expect(200);
      expect((await premium('ana')).premium).toBe(false);
    } finally {
      await db.query("UPDATE pets SET premium_only = false WHERE slug = 'koi'");
    }
  });

  it('assigns experiment variants once and counts conversions per variant', async () => {
    await user('ana');
    // Not running: nobody is assigned.
    expect((await http().get('/v1/config').set(as('ana')).expect(200)).body.experiments).toEqual({});
    await http().patch('/admin/experiments/paywall_plan').set(as('analyst')).send({ active: true }).expect(403);
    await http().patch('/admin/experiments/paywall_plan').set(as('boss')).send({ variants: [{ key: 'a', weight: 1 }] }).expect(400);
    await http().patch('/admin/experiments/paywall_plan').set(as('boss')).send({ active: true }).expect(200);
    const first = (await http().get('/v1/config').set(as('ana')).expect(200)).body.experiments.paywall_plan;
    expect(['yearly', 'monthly']).toContain(first);
    // Changing the weights later doesn't move people who are already in.
    await http().patch('/admin/experiments/paywall_plan').set(as('boss')).send({ variants: [{ key: 'yearly', weight: 0 }, { key: 'monthly', weight: 100 }] }).expect(200);
    expect((await http().get('/v1/config').set(as('ana')).expect(200)).body.experiments.paywall_plan).toBe(first);

    play.set('token-iiiiiiii');
    await verify('ana', 'token-iiiiiiii').expect(200);
    const list = (await http().get('/admin/experiments').set(as('analyst')).expect(200)).body;
    const variant = list.find((e: { key: string }) => e.key === 'paywall_plan').variants.find((v: { key: string }) => v.key === first);
    expect(variant).toMatchObject({ assigned: 1, converted: 1, rate: 100 });
  });

  const buyPack = (uid: string, token: string, productId = 'droplets_500') =>
    http().post('/v1/billing/verify-product').set(as(uid)).send({ productId, purchaseToken: token, priceMicros: 49_000_000, currency: 'INR' });
  const droplets = async (uid: string) => (await http().get('/v1/pets').set(as(uid)).expect(200)).body.droplets as number;

  it('adds Droplets for a bought pack exactly once, and consumes it', async () => {
    await user('ana');
    const before = await droplets('ana');
    play.setProduct('pack-aaaaaaaa');
    expect((await buyPack('ana', 'pack-aaaaaaaa').expect(200)).body).toEqual({ granted: 500, pending: false, droplets: before + 500 });
    expect(play.consumed).toEqual(['pack-aaaaaaaa']);
    // The app retries, or finds the purchase again on the next start: no second payout.
    expect((await buyPack('ana', 'pack-aaaaaaaa').expect(200)).body).toMatchObject({ granted: 0, droplets: before + 500 });
    expect((await db.query('SELECT consumed, droplets FROM product_purchases')).rows).toEqual([{ consumed: true, droplets: 500 }]);

    play.setProduct('pack-bbbbbbbb', { quantity: 2 });
    expect((await buyPack('ana', 'pack-bbbbbbbb', 'droplets_1200').expect(200)).body.granted).toBe(2400);
    expect(await droplets('ana')).toBe(before + 2900);
  });

  it('waits for pending payments and refuses unknown, cancelled or unchecked packs', async () => {
    await user('ana');
    const before = await droplets('ana');
    play.setProduct('pack-cccccccc', { state: 'pending' });
    expect((await buyPack('ana', 'pack-cccccccc').expect(200)).body).toMatchObject({ granted: 0, pending: true });
    expect(play.consumed).toEqual([]);
    play.setProduct('pack-cccccccc');
    expect((await buyPack('ana', 'pack-cccccccc').expect(200)).body.granted).toBe(500);

    await buyPack('ana', 'pack-cccccccc', 'premium').expect(400);
    play.setProduct('pack-dddddddd', { state: 'canceled' });
    await buyPack('ana', 'pack-dddddddd').expect(400);
    play.down = true;
    await buyPack('ana', 'pack-eeeeeeee').expect(502);
    expect(await droplets('ana')).toBe(before + 500);
  });

  it('a refunded pack takes its Droplets back', async () => {
    await user('ana');
    const before = await droplets('ana');
    play.setProduct('pack-ffffffff');
    await buyPack('ana', 'pack-ffffffff').expect(200);
    await rtdn({ oneTimeProductNotification: { notificationType: 1, purchaseToken: 'pack-ffffffff', sku: 'droplets_500' } }).expect(200);
    await rtdn({ voidedPurchaseNotification: { purchaseToken: 'pack-ffffffff', orderId: 'GPA.pack-ffffffff', productType: 2 } }).expect(200);
    await rtdn({ voidedPurchaseNotification: { purchaseToken: 'pack-ffffffff', orderId: 'GPA.pack-ffffffff', productType: 2 } }).expect(200);
    expect(await droplets('ana')).toBe(before);
    expect((await db.query("SELECT reason, delta FROM wallet_txns WHERE reason IN ('purchase', 'refund') ORDER BY id")).rows).toEqual([
      { reason: 'purchase', delta: 500 },
      { reason: 'refund', delta: -500 },
    ]);
    expect((await db.query('SELECT event_type FROM billing_events WHERE user_id IS NOT NULL ORDER BY id')).rows.map((r) => r.event_type)).toEqual([
      'droplets_purchased',
      'pack_purchased',
      'droplets_refunded',
    ]);
  });

  it('shows revenue and subscribers to admins', async () => {
    await user('ana');
    play.set('token-jjjjjjjj', { basePlanId: 'yearly', expiresAt: inDays(365) });
    await http().post('/v1/billing/verify').set(as('ana')).send({ productId: 'premium', purchaseToken: 'token-jjjjjjjj', priceMicros: 599_000_000, currency: 'INR' }).expect(200);
    await http().get('/admin/payments').set(as('helper')).expect(403);
    const summary = (await http().get('/admin/payments').set(as('boss')).expect(200)).body;
    expect(summary.plans).toEqual([expect.objectContaining({ plan: 'yearly', subscribers: 1, mrrMicros: 49_916_666, currency: 'INR' })]);
    expect(summary.new_30d).toBe(1);
    expect((await http().get('/admin/payments/subscriptions').set(as('boss')).expect(200)).body).toHaveLength(1);

    play.setProduct('pack-gggggggg');
    await buyPack('ana', 'pack-gggggggg').expect(200);
    expect((await http().get('/admin/payments').set(as('boss')).expect(200)).body.packs30d).toEqual([
      { productId: 'droplets_500', sold: 1, refunded: 0, revenueMicros: 49_000_000, currency: 'INR' },
    ]);
  });
});
