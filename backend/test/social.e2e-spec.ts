import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { randomUUID } from 'node:crypto';
import { Pool } from 'pg';
import request from 'supertest';
import { AppModule } from '../src/app.module';
import { configureApp } from '../src/app.setup';
import { PG_POOL } from '../src/infra/database/database.module';
import { AccountAdmin, TokenVerifier } from '../src/infra/firebase/token-verifier';
import { CODE_MISS_LIMITS } from '../src/modules/friends/friends.service';
import { PushMessage, PushSender } from '../src/modules/notifications/push';

class FakeVerifier extends TokenVerifier {
  async verify(token: string) {
    if (!token.startsWith('token-')) throw new Error('invalid token');
    const name = token.slice('token-'.length);
    return { uid: name, email: `${name}@example.com`, emailVerified: true };
  }
}

class FakePush extends PushSender {
  sent: { tokens: string[]; message: PushMessage }[] = [];
  dead = new Set<string>();
  async send(tokens: string[], message: PushMessage) {
    this.sent.push({ tokens, message });
    return tokens.filter((t) => this.dead.has(t));
  }
}

class FakeAccounts extends AccountAdmin {
  async revokeSessions() {}
  async deleteAccount() {}
}

describe('v1.1 social: Droplets, friends, nudges, buddies (e2e)', () => {
  let app: INestApplication;
  let db: Pool;
  const push = new FakePush();

  beforeAll(async () => {
    const moduleRef = await Test.createTestingModule({ imports: [AppModule] })
      .overrideProvider(TokenVerifier)
      .useValue(new FakeVerifier())
      .overrideProvider(AccountAdmin)
      .useValue(new FakeAccounts())
      .overrideProvider(PushSender)
      .useValue(push)
      .compile();
    app = configureApp(moduleRef.createNestApplication());
    await app.init();
    db = app.get(PG_POOL);
  });

  afterAll(() => app.close());

  beforeEach(async () => {
    await db.query(
      'TRUNCATE users, drink_logs, daily_totals, wallet_txns, user_pets, friendships, nudges, reports, devices, notification_sends, audit_log, admin_users CASCADE',
    );
    await db.query("INSERT INTO admin_users (email, role) VALUES ('boss@example.com', 'admin'), ('helper@example.com', 'support'), ('writer@example.com', 'content')");
    // The catalog isn't truncated; undo the pricing test's change.
    await db.query("UPDATE pets SET price_droplets = 150 WHERE slug = 'froggy'");
    push.sent = [];
    push.dead.clear();
  });

  const as = (who: string) => ({ Authorization: `Bearer token-${who}` });
  const http = () => request(app.getHttpServer());

  /** Creates a phone user who is awake around the clock, with a name and a 2 L goal. */
  const user = async (uid: string, name = uid) => {
    await http().patch('/v1/me').set(as(uid)).send({ name, goalMl: 2000, wakeTime: '00:00', sleepTime: '23:59', tz: 'UTC' }).expect(200);
    return (await db.query('SELECT id FROM users WHERE firebase_uid = $1', [uid])).rows[0].id as string;
  };
  const drink = (uid: string, ml: number, at = new Date()) =>
    http()
      .post('/v1/logs:batch')
      .set(as(uid))
      .send({ logs: [{ id: randomUUID(), amountMl: ml, loggedAt: at.toISOString(), source: 'APP' }] })
      .expect(200);
  const codeOf = async (uid: string) => (await http().get('/v1/friends/me').set(as(uid)).expect(200)).body.code as string;
  // The code is fetched first: a request started inside another one would close the shared test server.
  const befriend = async (a: string, b: string) => {
    const code = await codeOf(b);
    return http().post('/v1/friends').set(as(a)).send({ code }).expect(201);
  };

  describe('Droplets', () => {
    it('earns one per glass, up to 12 a day, plus 5 for reaching the goal', async () => {
      await user('ana');
      await drink('ana', 750);
      expect((await http().get('/v1/pets').set(as('ana')).expect(200)).body.droplets).toBe(3);
      await drink('ana', 1500); // 2250 ml: goal met, 9 glasses
      expect((await http().get('/v1/pets').set(as('ana')).expect(200)).body.droplets).toBe(9 + 5);
      await drink('ana', 2000); // capped at 12 glasses
      expect((await http().get('/v1/pets').set(as('ana')).expect(200)).body.droplets).toBe(12 + 5);
    });

    it('takes removed drinks back out', async () => {
      await user('ana');
      const id = randomUUID();
      const at = new Date().toISOString();
      await http().post('/v1/logs:batch').set(as('ana')).send({ logs: [{ id, amountMl: 500, loggedAt: at, source: 'APP' }] }).expect(200);
      await http().post('/v1/logs:batch').set(as('ana')).send({ logs: [{ id, amountMl: 500, loggedAt: at, source: 'APP', deleted: true }] }).expect(200);
      expect((await http().get('/v1/pets').set(as('ana')).expect(200)).body.droplets).toBe(0);
    });

    it('counts a streak of days with the goal met', async () => {
      await user('ana');
      const day = 86_400_000;
      for (const back of [2, 1, 0]) await drink('ana', 2000, new Date(Date.now() - back * day));
      expect((await http().get('/v1/pets').set(as('ana')).expect(200)).body.streak).toEqual({ current: 3, best: 3 });
    });
  });

  describe('friends', () => {
    it('adds by code, shows progress and pet, and removes', async () => {
      await user('ana', 'Ana');
      const bo = await user('bo', 'Bo');
      const code = await codeOf('bo');
      expect(code).toMatch(/^[A-Z2-9]{6}$/);
      expect(await codeOf('bo')).toBe(code); // stable
      await http().post('/v1/friends').set(as('bo')).send({ code }).expect(400); // own code
      await http().post('/v1/friends').set(as('ana')).send({ code: 'ZZZZZZ' }).expect(404);
      const added = await http().post('/v1/friends').set(as('ana')).send({ code: ` ${code.toLowerCase()} ` }).expect(201);
      expect(added.body).toMatchObject({ id: bo, name: 'Bo', pet: 'koi', todayMl: 0 });

      await drink('bo', 1000);
      const list = (await http().get('/v1/friends').set(as('ana')).expect(200)).body;
      expect(list).toEqual([expect.objectContaining({ name: 'Bo', todayMl: 1000, goalMl: 2000, percent: 50 })]);
      expect((await http().get('/v1/friends').set(as('bo')).expect(200)).body[0].name).toBe('Ana'); // both ways

      await http().delete(`/v1/friends/${bo}`).set(as('ana')).expect(200);
      expect((await http().get('/v1/friends').set(as('bo')).expect(200)).body).toEqual([]);
    });

    it('a block stops the other person adding you again', async () => {
      await user('ana');
      const bo = await user('bo');
      await befriend('ana', 'bo');
      await http().post(`/v1/friends/${bo}/block`).set(as('ana')).expect(200);
      expect((await http().get('/v1/friends').set(as('ana')).expect(200)).body).toEqual([]);
      const anaCode = await codeOf('ana');
      await http().post('/v1/friends').set(as('bo')).send({ code: anaCode }).expect(403);
    });

    it('pauses someone who keeps trying wrong codes, even before a right one', async () => {
      await user('ana');
      await user('bo');
      const code = await codeOf('bo');
      for (let i = 0; i < CODE_MISS_LIMITS.max; i++) {
        await http().post('/v1/friends').set(as('ana')).send({ code: `ZZZZ${String(i).padStart(2, '2')}` }).expect(404);
      }
      const paused = await http().post('/v1/friends').set(as('ana')).send({ code }).expect(429);
      expect(paused.body.message).toContain('Too many wrong codes');
      expect(paused.body.retryAfterSeconds).toBeGreaterThan(0);
      // Only that account: someone else can still add with the right code.
      await user('cy');
      await http().post('/v1/friends').set(as('cy')).send({ code }).expect(201);
    });

    it('rejects rude names', async () => {
      await http().patch('/v1/me').set(as('ana')).send({ name: 'fuckface' }).expect(400);
      await http().patch('/v1/me').set(as('ana')).send({ name: '<script>' }).expect(400);
      await http().patch('/v1/me').set(as('ana')).send({ name: '  Priya   S ' }).expect(200);
      expect((await http().get('/v1/me').set(as('ana')).expect(200)).body.name).toBe('Priya S');
    });
  });

  describe('shared pond', () => {
    it('is as full as the friend furthest behind, with a shared streak', async () => {
      await user('ana', 'Ana');
      const bo = await user('bo', 'Bo');
      const ana = (await db.query("SELECT id FROM users WHERE firebase_uid = 'ana'")).rows[0].id;
      await http().get(`/v1/friends/${bo}/pond`).set(as('ana')).expect(404);
      await befriend('ana', 'bo');
      const day = 86_400_000;
      for (const back of [1, 0]) {
        await drink('ana', 2000, new Date(Date.now() - back * day));
        await drink('bo', 2000, new Date(Date.now() - back * day));
      }
      await drink('ana', 500);
      let pond = (await http().get(`/v1/friends/${bo}/pond`).set(as('ana')).expect(200)).body;
      expect(pond).toMatchObject({ level: 100, me: { name: 'Ana', percent: 100 }, friend: { name: 'Bo', pet: 'koi' }, streak: { current: 2, best: 2 } });
      // A new friend who hasn't had anything today keeps the pond low.
      const cy = await user('cy', 'Cy');
      await befriend('ana', 'cy');
      pond = (await http().get(`/v1/friends/${cy}/pond`).set(as('ana')).expect(200)).body;
      expect(pond).toMatchObject({ level: 0, streak: { current: 0, best: 0 } });
      expect(ana).toBeTruthy();
    });
  });

  describe('nudges', () => {
    it('pushes to the friend, then waits an hour before the next', async () => {
      await user('ana', 'Ana');
      const bo = await user('bo', 'Bo');
      await http().post('/v1/devices').set(as('bo')).send({ token: 'bo-phone-token-123456789', appVersion: '7' }).expect(200);
      await befriend('ana', 'bo');

      const res = await http().post(`/v1/friends/${bo}/nudge`).set(as('ana')).expect(200);
      expect(res.body).toEqual({ sent: true, delivered: true });
      expect(push.sent).toHaveLength(1);
      expect(push.sent[0].tokens).toEqual(['bo-phone-token-123456789']);
      expect(push.sent[0].message).toMatchObject({ title: 'Ana nudged you', data: { type: 'nudge', fromName: 'Ana', fromPet: 'koi' } });

      const again = await http().post(`/v1/friends/${bo}/nudge`).set(as('ana')).expect(429);
      expect(again.body.retryAfterSeconds).toBeGreaterThan(3500);
      const list = (await http().get('/v1/friends').set(as('ana')).expect(200)).body;
      expect(list[0].canNudgeAt).not.toBeNull();
      expect((await http().get('/v1/friends').set(as('bo')).expect(200)).body[0].nudgedMeAt).not.toBeNull();
    });

    it("won't nudge strangers or sleeping friends, and forgets dead tokens", async () => {
      await user('ana');
      const bo = await user('bo');
      await http().post(`/v1/friends/${bo}/nudge`).set(as('ana')).expect(404);
      await befriend('ana', 'bo');
      // Bo sleeps all day long, except for one minute an hour ago.
      await db.query(
        `UPDATE users SET wake_time = (now() - interval '1 hour')::time, sleep_time = (now() - interval '59 minutes')::time WHERE id = $1`,
        [bo],
      );
      await http().post(`/v1/friends/${bo}/nudge`).set(as('ana')).expect(409);

      await db.query("UPDATE users SET wake_time = '00:00', sleep_time = '23:59' WHERE id = $1", [bo]);
      await http().post('/v1/devices').set(as('bo')).send({ token: 'uninstalled-token-123456789' }).expect(200);
      push.dead.add('uninstalled-token-123456789');
      expect((await http().post(`/v1/friends/${bo}/nudge`).set(as('ana')).expect(200)).body.delivered).toBe(false);
      expect((await db.query('SELECT count(*)::int AS n FROM devices')).rows[0].n).toBe(0);
    });

    it('caps how many nudges one person receives a day', async () => {
      const bo = await user('bo');
      for (let i = 0; i < 10; i++) await db.query("INSERT INTO nudges (from_user, to_user) VALUES (gen_random_uuid(), $1)", [bo]);
      await user('ana');
      await befriend('ana', 'bo');
      const res = await http().post(`/v1/friends/${bo}/nudge`).set(as('ana')).expect(429);
      expect(res.body.message).toMatch('plenty of nudges');
    });
  });

  describe('reports and moderation', () => {
    it('reports a friend, and the moderators see and resolve it', async () => {
      await user('ana');
      const bo = await user('bo', 'Rude Bo');
      await befriend('ana', 'bo');
      await http().post(`/v1/friends/${bo}/report`).set(as('ana')).send({ reason: 'name', details: 'offensive', block: true }).expect(200);
      expect((await http().get('/v1/friends').set(as('ana')).expect(200)).body).toEqual([]);

      await http().get('/admin/reports').set(as('writer')).expect(403);
      const open = (await http().get('/admin/reports').set(as('helper')).expect(200)).body;
      expect(open).toEqual([expect.objectContaining({ reason: 'name', reportedName: 'Rude Bo', reportsAgainst: 1 })]);
      await http().post(`/admin/users/${bo}/actions`).set(as('helper')).send({ action: 'clear-name', reason: 'rude name report' }).expect(200);
      expect((await http().get('/v1/me').set(as('bo')).expect(200)).body.name).toBeNull();
      await http().post(`/admin/reports/${open[0].id}`).set(as('helper')).send({ status: 'resolved', note: 'name cleared' }).expect(200);
      expect((await http().get('/admin/reports').set(as('helper')).expect(200)).body).toEqual([]);
    });
  });

  describe('buddies', () => {
    it('adopts with enough Droplets (never twice), and switches the active buddy', async () => {
      const ana = await user('ana');
      await http().post('/v1/pets/froggy/adopt').set(as('ana')).expect(400); // 0 Droplets
      await http().post(`/admin/users/${ana}/actions`).set(as('helper')).send({ action: 'grant-droplets', amount: 200, reason: 'sorry for the bug' }).expect(200);

      // Two taps at once: exactly one wins.
      const [a, b] = await Promise.all([
        http().post('/v1/pets/froggy/adopt').set(as('ana')),
        http().post('/v1/pets/froggy/adopt').set(as('ana')),
      ]);
      expect([a.status, b.status].sort()).toEqual([200, 409]);
      const after = (await http().get('/v1/pets').set(as('ana')).expect(200)).body;
      expect(after.droplets).toBe(50);
      expect(after.pets.find((p: { slug: string }) => p.slug === 'froggy')).toMatchObject({ owned: true, youngName: 'Tadpole', evolvesAtStreak: 7 });
      expect(after.pets.find((p: { slug: string }) => p.slug === 'olli').owned).toBe(true);

      await http().post('/v1/pets/axolotl/activate').set(as('ana')).expect(403);
      expect((await http().post('/v1/pets/froggy/activate').set(as('ana')).expect(200)).body.active).toBe('froggy');

      // Friends see the new buddy.
      await user('bo');
      await befriend('bo', 'ana');
      expect((await http().get('/v1/friends').set(as('bo')).expect(200)).body[0].pet).toBe('froggy');
    });

    it('buys pond decorations and switches them on and off', async () => {
      const ana = await user('ana');
      await http().post(`/admin/users/${ana}/actions`).set(as('helper')).send({ action: 'grant-droplets', amount: 100, reason: 'test' }).expect(200);
      const bought = (await http().post('/v1/pets/lotus/adopt').set(as('ana')).expect(200)).body;
      expect(bought.decor).toEqual(['lotus']); // straight into the pond
      expect(bought.droplets).toBe(40);
      expect(bought.pets.find((p: { slug: string }) => p.slug === 'lotus')).toMatchObject({ kind: 'decor', owned: true, placed: true });
      expect((await http().post('/v1/pets/lotus/place').set(as('ana')).send({ on: false }).expect(200)).body.decor).toEqual([]);
      await http().post('/v1/pets/lanterns/place').set(as('ana')).send({ on: true }).expect(403); // not bought
      await http().post('/v1/pets/lotus/activate').set(as('ana')).expect(403); // decorations can't live in the pond as a buddy
    });

    it('lets the content team price buddies, but Olli stays free', async () => {
      await http().patch('/admin/pets/froggy').set(as('helper')).send({ price: 10 }).expect(403);
      expect((await http().patch('/admin/pets/froggy').set(as('writer')).send({ price: 120 }).expect(200)).body.price).toBe(120);
      await http().patch('/admin/pets/olli').set(as('writer')).send({ price: 50 }).expect(400);
    });
  });

  it('serves the invite page for a friend code, with the name escaped', async () => {
    const ana = await user('ana', 'Ana');
    const code = await codeOf('ana');
    const page = await http().get(`/f/${code.toLowerCase()}`).expect(200);
    expect(page.text).toContain('Ana invited you');
    expect(page.text).toContain(code);
    // Names are checked on the way in, but the page must be safe even if one slipped through.
    await db.query("UPDATE users SET name = 'Ana <script>' WHERE id = $1", [ana]);
    expect((await http().get(`/f/${code}`).expect(200)).text).toContain('Ana &lt;script&gt; invited you');
    expect((await http().get('/f/NOPE12').expect(200)).text).toContain('no longer valid');
  });

  it('stops telling a code guesser which invite codes are real, and locks the page down', async () => {
    await user('ana', 'Ana');
    const code = await codeOf('ana');
    const guesser = { 'X-Forwarded-For': '203.0.113.7' };
    for (let i = 0; i < 20; i++) await http().get(`/f/NOPE${String(i).padStart(2, '2')}`).set(guesser).expect(200);
    // Now a real code and a made-up one look the same, and neither shows the name.
    const real = (await http().get(`/f/${code}`).set(guesser).expect(200)).text;
    const fake = (await http().get('/f/NOPE99').set(guesser).expect(200)).text;
    expect(real).not.toContain('Ana');
    expect(real.split(code).join('CODE')).toBe(fake.split('NOPE99').join('CODE'));
    // Earlier X-Forwarded-For entries come from the visitor, so changing them doesn't help.
    expect((await http().get(`/f/${code}`).set({ 'X-Forwarded-For': '198.51.100.1, 203.0.113.7' }).expect(200)).text).not.toContain('Ana');
    // Everyone else still sees whose invite it is.
    const page = await http().get(`/f/${code}`).set({ 'X-Forwarded-For': '203.0.113.8' }).expect(200);
    expect(page.text).toContain('Ana invited you');
    expect(page.headers['content-security-policy']).toContain("default-src 'none'");
    expect(page.headers['x-frame-options']).toBe('DENY');
    expect(page.headers['x-content-type-options']).toBe('nosniff');
    expect(page.headers['x-powered-by']).toBeUndefined();
  });

  it('deleting an account removes its friendships and reports', async () => {
    await user('ana');
    const bo = await user('bo');
    await befriend('ana', 'bo');
    await http().post(`/v1/friends/${bo}/report`).set(as('ana')).send({ reason: 'other' }).expect(200);
    await http().delete('/v1/me').set(as('bo')).expect(200);
    expect((await db.query('SELECT count(*)::int AS n FROM friendships')).rows[0].n).toBe(0);
    expect((await db.query('SELECT count(*)::int AS n FROM reports')).rows[0].n).toBe(0);
  });
});
