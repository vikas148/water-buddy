import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { Pool } from 'pg';
import request from 'supertest';
import { AppModule } from '../src/app.module';
import { configureApp } from '../src/app.setup';
import { PG_POOL } from '../src/infra/database/database.module';
import { AccountAdmin, TokenVerifier } from '../src/infra/firebase/token-verifier';
import { DEFAULT_ADS, TEST_AD_UNITS } from '../src/modules/ads/ads-settings';

class FakeVerifier extends TokenVerifier {
  async verify(token: string) {
    if (!token.startsWith('token-')) throw new Error('invalid token');
    const name = token.slice('token-'.length);
    return { uid: name, email: `${name}@example.com`, emailVerified: true };
  }
}

const UNIT = 'ca-app-pub-1234567890123456/1234567890';

/** Ads in India: rewarded (2 a day, 20 Droplets) and a banner on Stats. */
const IN_ONLY = {
  ...DEFAULT_ADS,
  enabled: true,
  testAds: false,
  countries: { mode: 'only', list: ['IN'] },
  newUserGraceDays: 0,
  rewarded: { ...DEFAULT_ADS.rewarded, enabled: true, adUnitId: UNIT, droplets: 20, perDay: 2 },
  banner: { ...DEFAULT_ADS.banner, enabled: true, adUnitId: UNIT, screens: ['stats'] },
};

describe('ads (e2e)', () => {
  let app: INestApplication;
  let db: Pool;

  beforeAll(async () => {
    const moduleRef = await Test.createTestingModule({ imports: [AppModule] })
      .overrideProvider(TokenVerifier)
      .useValue(new FakeVerifier())
      .overrideProvider(AccountAdmin)
      .useValue({ revokeSessions: async () => undefined, deleteAccount: async () => undefined })
      .compile();
    app = configureApp(moduleRef.createNestApplication());
    await app.init();
    db = app.get(PG_POOL);
  });

  afterAll(() => app.close());

  beforeEach(async () => {
    await db.query('TRUNCATE users, ads_settings, wallet_txns, promo_entitlements, subscriptions, audit_log, admin_users CASCADE');
    await db.query("INSERT INTO admin_users (email, role) VALUES ('boss@example.com', 'admin'), ('analyst@example.com', 'analyst')");
  });

  const as = (who: string) => ({ Authorization: `Bearer token-${who}` });
  const http = () => request(app.getHttpServer());
  /** A phone user who picked [country] in the app; returns their id. */
  const person = async (uid: string, country: string) => {
    await http().patch('/v1/me').set(as(uid)).send({ country }).expect(200);
    return (await db.query('SELECT id FROM users WHERE firebase_uid = $1', [uid])).rows[0].id as string;
  };
  const adsOf = async (uid: string) => (await http().get('/v1/config').set(as(uid)).expect(200)).body.ads;
  const save = (settings: unknown, who = 'boss') => http().put('/admin/ads').set(as(who)).send({ settings, reason: 'launch ads in India' });

  it('shows no ads until an admin turns them on', async () => {
    await person('priya', 'IN');
    expect(await adsOf('priya')).toEqual({ show: false, rewarded: null, banner: null, interstitial: null });
    expect((await http().get('/admin/ads').set(as('analyst')).expect(200)).body.settings).toEqual(DEFAULT_ADS);
  });

  it('lets admins (not analysts) set ads, checks them, and keeps an audit trail', async () => {
    await save(IN_ONLY, 'analyst').expect(403);
    await save({ ...IN_ONLY, countries: { mode: 'only', list: [] } }).expect(400);
    await save({ ...IN_ONLY, rewarded: { ...IN_ONLY.rewarded, adUnitId: '' } }).expect(400);
    const saved = (await save(IN_ONLY).expect(200)).body;
    expect(saved).toMatchObject({ settings: { enabled: true, countries: { mode: 'only', list: ['IN'] } }, updatedBy: 'boss@example.com' });
    await save({ ...IN_ONLY, enabled: false }).expect(200);
    const audit = await db.query("SELECT action, reason FROM audit_log WHERE target = 'ads' ORDER BY id");
    expect(audit.rows).toEqual([
      { action: 'ads.update', reason: 'launch ads in India' },
      { action: 'ads.off', reason: 'launch ads in India' },
    ]);
  });

  it('serves ads only where they are switched on, and never to Premium', async () => {
    await person('priya', 'IN');
    await person('sam', 'US');
    const premium = await person('raj', 'IN');
    await db.query("INSERT INTO promo_entitlements (user_id, expires_at, reason) VALUES ($1, now() + interval '30 days', 'test')", [premium]);
    await save(IN_ONLY).expect(200);

    expect(await adsOf('priya')).toEqual({
      show: true,
      rewarded: { adUnitId: UNIT, droplets: 20, perDay: 2, remainingToday: 2, minSecondsBetween: 30, screens: ['shop', 'collection'], slots: [], perSlot: 0 },
      banner: { adUnitId: UNIT, screens: ['stats'], slots: [], perSlot: 0 },
      interstitial: null,
    });
    expect((await adsOf('sam')).show).toBe(false);
    expect((await adsOf('raj')).show).toBe(false);

    // Everywhere except India, with Google's test ads.
    await save({ ...IN_ONLY, testAds: true, countries: { mode: 'except', list: ['IN'] } }).expect(200);
    expect((await adsOf('priya')).show).toBe(false);
    expect((await adsOf('sam')).rewarded.adUnitId).toBe(TEST_AD_UNITS.rewarded);

    // A new account waits out its first days.
    await save({ ...IN_ONLY, newUserGraceDays: 3 }).expect(200);
    expect((await adsOf('priya')).show).toBe(false);
    await db.query("UPDATE users SET created_at = now() - interval '4 days'");
    expect((await adsOf('priya')).show).toBe(true);
  });

  it('pays Droplets for a rewarded ad, up to the daily limit', async () => {
    const id = await person('priya', 'IN');
    await http().post('/v1/ads/reward').set(as('priya')).expect(403); // ads off
    await save(IN_ONLY).expect(200);

    const first = (await http().post('/v1/ads/reward').set(as('priya')).expect(200)).body;
    expect(first).toEqual({ granted: 20, droplets: 20, remainingToday: 1 });
    // Straight after: too quick to be another real ad.
    await http().post('/v1/ads/reward').set(as('priya')).expect(429);
    await db.query("UPDATE wallet_txns SET created_at = created_at - interval '1 minute' WHERE user_id = $1", [id]);
    expect((await http().post('/v1/ads/reward').set(as('priya')).expect(200)).body).toMatchObject({ droplets: 40, remainingToday: 0 });
    await db.query("UPDATE wallet_txns SET created_at = created_at - interval '1 minute' WHERE user_id = $1", [id]);
    const limit = await http().post('/v1/ads/reward').set(as('priya')).expect(429);
    expect(limit.body.message).toContain("That's all");
    expect((await adsOf('priya')).rewarded.remainingToday).toBe(0);

    // The admin page counts them.
    expect((await http().get('/admin/ads').set(as('boss')).expect(200)).body.stats).toEqual({ rewards24h: 2, rewards7d: 2, droplets7d: 40, viewers7d: 1 });
  });

  it('pays rewarded Droplets only in the ad hours, once per time slot', async () => {
    const id = await person('priya', 'IN');
    await db.query("UPDATE users SET tz = 'UTC' WHERE id = $1", [id]);
    const hhmm = (m: number) => `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;
    const nowMin = new Date().getUTCHours() * 60 + new Date().getUTCMinutes();
    // A slot around now, and one far from it.
    const around = { from: hhmm(Math.max(0, nowMin - 60)), to: hhmm(Math.min(23 * 60 + 59, nowMin + 60)) };
    const farStart = ((Math.floor(nowMin / 60) + 12) % 24) * 60;
    const far = { from: hhmm(farStart), to: hhmm(farStart + 30) };
    const hours = (slots: { from: string; to: string }[]) => ({ ...IN_ONLY, schedule: { anyTime: false, slots, perSlot: 1 }, rewarded: { ...IN_ONLY.rewarded, perDay: 3 } });

    await save(hours([far])).expect(200);
    expect((await adsOf('priya')).rewarded).toMatchObject({ slots: [far], perSlot: 1 });
    const closed = await http().post('/v1/ads/reward').set(as('priya')).expect(429);
    expect(closed.body.message).toContain('Rewarded ads are on at');
    expect(closed.body.message).toContain('Next one');

    await save(hours([around])).expect(200);
    await http().post('/v1/ads/reward').set(as('priya')).expect(200);
    await db.query("UPDATE wallet_txns SET created_at = created_at - interval '1 minute' WHERE user_id = $1", [id]);
    // Still within the daily limit (3), but this slot's one is used.
    const used = await http().post('/v1/ads/reward').set(as('priya')).expect(429);
    expect(used.body.message).toContain("That's the ad for now");
  });
});
