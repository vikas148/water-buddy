import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { Pool } from 'pg';
import request from 'supertest';
import { AppModule } from '../src/app.module';
import { configureApp } from '../src/app.setup';
import { PG_POOL } from '../src/infra/database/database.module';
import { TokenVerifier } from '../src/infra/firebase/token-verifier';

class FakeVerifier extends TokenVerifier {
  async verify(token: string) {
    if (!token.startsWith('token-')) throw new Error('invalid token');
    const name = token.slice('token-'.length);
    return { uid: name, email: `${name}@example.com`, emailVerified: true };
  }
}

describe('Waitlist page sign-ups (e2e)', () => {
  let app: INestApplication;
  let db: Pool;
  let ip = 0;
  const http = () => request(app.getHttpServer());
  // Each test signs up from its own address, so the per-address limit only applies where tested.
  const from = () => `203.0.113.${++ip}, 10.0.0.1`;
  const join = (body: object, addr = from()) => http().post('/v1/waitlist').set('X-Forwarded-For', addr).send(body);

  beforeAll(async () => {
    const moduleRef = await Test.createTestingModule({ imports: [AppModule] }).overrideProvider(TokenVerifier).useValue(new FakeVerifier()).compile();
    app = configureApp(moduleRef.createNestApplication());
    await app.init();
    db = app.get(PG_POOL);
  });

  afterAll(() => app.close());

  beforeEach(async () => {
    await db.query('TRUNCATE waitlist, users, promo_entitlements, audit_log, admin_users CASCADE');
    await db.query("INSERT INTO admin_users (email, role) VALUES ('boss@example.com', 'admin'), ('writer@example.com', 'content')");
  });

  it('puts people in line, keeps the first place on a second try, and counts friends who came by a share link', async () => {
    const ana = await join({ email: 'Ana@Example.com', name: 'Ana', buddy: 'koi', platform: 'iphone', source: 'IG' }).expect(200);
    expect(ana.body).toMatchObject({ position: 1, alreadyJoined: false });
    expect(ana.body.refCode).toMatch(/^[a-f0-9]{8}$/);

    const again = await join({ email: 'ana@example.com', buddy: 'olli' }).expect(200);
    expect(again.body).toEqual({ position: 1, refCode: ana.body.refCode, alreadyJoined: true });

    const bo = await join({ email: 'bo@example.com', buddy: 'olli', ref: ana.body.refCode }).expect(200);
    expect(bo.body).toMatchObject({ position: 2, alreadyJoined: false });
    // An unknown share code is just ignored.
    await join({ email: 'cy@example.com', buddy: 'koi', ref: 'nope1234' }).expect(200);

    const { rows } = await db.query('SELECT email, name, buddy, platform, source, referred_by FROM waitlist ORDER BY created_at');
    expect(rows).toEqual([
      { email: 'Ana@Example.com', name: 'Ana', buddy: 'koi', platform: 'iphone', source: 'ig', referred_by: null },
      { email: 'bo@example.com', name: null, buddy: 'olli', platform: null, source: null, referred_by: ana.body.refCode },
      { email: 'cy@example.com', name: null, buddy: 'koi', platform: null, source: null, referred_by: null },
    ]);
    expect((await http().get('/v1/waitlist/count').expect(200)).body).toEqual({ count: 3 });
  });

  it('turns away bad input, quietly ignores bots, and limits sign-ups per address', async () => {
    await join({ email: 'not-an-email', buddy: 'koi' }).expect(400);
    await join({ email: 'a@example.com', buddy: 'shark' }).expect(400);
    await join({ email: 'a@example.com', buddy: 'koi', platform: 'blackberry' }).expect(400);
    const bot = await join({ email: 'bot@example.com', buddy: 'koi', website: 'http://spam.example' }).expect(200);
    expect(bot.body.position).toBe(0);

    const addr = '198.51.100.7';
    for (let i = 0; i < 5; i++) await join({ email: `p${i}@example.com`, buddy: 'koi' }, addr).expect(200);
    await join({ email: 'p5@example.com', buddy: 'koi' }, addr).expect(429);
    expect((await db.query('SELECT count(*)::int AS n FROM waitlist')).rows[0].n).toBe(5);
  });

  it('gives a free month of Premium, once, when someone on the list opens the app with that email', async () => {
    const config = (token: string) => http().get('/v1/config').set('Authorization', `Bearer ${token}`).expect(200);
    await join({ email: 'Ana@Example.com', buddy: 'koi', platform: 'android' }).expect(200);

    // Not on the list: nothing.
    expect((await config('token-cy')).body.premium).toMatchObject({ premium: false, gift: null });

    const first = (await config('token-ana')).body.premium;
    expect(first).toMatchObject({ premium: true, source: 'promo', gift: 'waitlist' });
    const days = (new Date(first.until).getTime() - Date.now()) / 86_400_000;
    expect(days).toBeGreaterThan(27);
    expect(days).toBeLessThan(32);
    await config('token-ana');
    expect((await db.query('SELECT count(*)::int AS n FROM promo_entitlements')).rows[0].n).toBe(1);
    expect((await db.query('SELECT claimed_at FROM waitlist')).rows[0].claimed_at).not.toBeNull();

    // Deleting the account and starting again with the same email doesn't bring a second month.
    await db.query('DELETE FROM promo_entitlements');
    await db.query('DELETE FROM users');
    expect((await config('token-ana')).body.premium).toMatchObject({ premium: false });
    expect((await db.query('SELECT count(*)::int AS n FROM promo_entitlements')).rows[0].n).toBe(0);

    const summary = (await http().get('/admin/waitlist').set('Authorization', 'Bearer token-boss').expect(200)).body;
    expect(summary.claimed).toBe(1);
    expect(summary.people[0].claimedAt).not.toBeNull();
  });

  it('shows the list to admins, exports it, and removes people who ask', async () => {
    const ana = await join({ email: 'ana@example.com', name: 'Ana', buddy: 'koi', platform: 'android', source: 'yt' }).expect(200);
    await join({ email: 'bo@example.com', buddy: 'olli', ref: ana.body.refCode }).expect(200);

    await http().get('/admin/waitlist').expect(401);
    await http().get('/admin/waitlist').set('Authorization', 'Bearer token-writer').expect(403);
    const summary = (await http().get('/admin/waitlist').set('Authorization', 'Bearer token-boss').expect(200)).body;
    expect(summary).toMatchObject({ total: 2, last7d: 2, referred: 1 });
    expect(summary.weekly).toHaveLength(12);
    expect(summary.weekly.at(-1).signups).toBe(2);
    expect(summary.buddies).toEqual(expect.arrayContaining([{ buddy: 'koi', signups: 1 }, { buddy: 'olli', signups: 1 }]));
    expect(summary.sources).toEqual(expect.arrayContaining([{ source: 'yt', signups: 1 }, { source: '(direct)', signups: 1 }]));
    expect(summary.phones).toEqual(expect.arrayContaining([{ platform: 'android', signups: 1 }, { platform: '(not asked)', signups: 1 }]));
    expect(summary.sharers).toEqual([{ refCode: ana.body.refCode, name: 'Ana', email: 'ana@example.com', friends: 1 }]);
    expect(summary.people.map((p: { email: string }) => p.email)).toEqual(['bo@example.com', 'ana@example.com']);
    const found = (await http().get('/admin/waitlist?q=ANA').set('Authorization', 'Bearer token-boss').expect(200)).body;
    expect(found.people).toHaveLength(1);

    const csv = await http().get('/admin/waitlist/waitlist.csv').set('Authorization', 'Bearer token-boss').expect(200);
    expect(csv.text.split('\n')[0]).toBe('joined_at,email,name,buddy,phone,source,referred_by,ref_code,free_month_claimed_at');
    expect(csv.text).toContain('"ana@example.com","Ana","koi","android","yt"');

    const bo = summary.people[0];
    await http().delete(`/admin/waitlist/${bo.id}`).set('Authorization', 'Bearer token-boss').expect(200);
    await http().delete(`/admin/waitlist/${bo.id}`).set('Authorization', 'Bearer token-boss').expect(404);
    expect((await http().get('/v1/waitlist/count').expect(200)).body).toEqual({ count: 1 });
    const audit = await db.query("SELECT action FROM audit_log WHERE action = 'waitlist.remove'");
    expect(audit.rows).toHaveLength(1);
  });
});
