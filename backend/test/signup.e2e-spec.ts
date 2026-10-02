import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { Pool } from 'pg';
import request from 'supertest';
import { AppModule } from '../src/app.module';
import { configureApp } from '../src/app.setup';
import { PG_POOL } from '../src/infra/database/database.module';
import { AccountAdmin, TokenVerifier } from '../src/infra/firebase/token-verifier';
import { PushMessage, PushSender } from '../src/modules/notifications/push';

/** "token-ana" is a guest; "google-ana" is Ana signed in with Google (ana@gmail.com, verified). */
class FakeVerifier extends TokenVerifier {
  async verify(token: string) {
    const [kind, name] = token.split('-');
    if (kind === 'token') return { uid: name, emailVerified: false };
    if (kind === 'google') return { uid: name, email: `${name[0].toUpperCase()}${name.slice(1)}@Gmail.com`, emailVerified: true };
    throw new Error('invalid token');
  }
}

class FakePush extends PushSender {
  dead = new Set<string>();
  async send(_tokens: string[], _message: PushMessage) {
    return [];
  }
  async validate(token: string) {
    return !this.dead.has(token);
  }
}

describe('sign-up: Google accounts, the survey, the first buddy and restoring a phone (e2e)', () => {
  let app: INestApplication;
  let db: Pool;
  const push = new FakePush();

  beforeAll(async () => {
    process.env.CRON_TOKEN = 'cron-secret';
    const moduleRef = await Test.createTestingModule({ imports: [AppModule] })
      .overrideProvider(TokenVerifier)
      .useValue(new FakeVerifier())
      .overrideProvider(AccountAdmin)
      .useValue({ revokeSessions: async () => undefined, deleteAccount: async () => undefined })
      .overrideProvider(PushSender)
      .useValue(push)
      .compile();
    app = configureApp(moduleRef.createNestApplication());
    await app.init();
    db = app.get(PG_POOL);
  });

  afterAll(() => app.close());

  beforeEach(async () => {
    await db.query('TRUNCATE users, drink_logs, daily_totals, wallet_txns, user_pets, devices, audit_log, admin_users CASCADE');
    await db.query("INSERT INTO admin_users (email, role) VALUES ('helper@gmail.com', 'support')");
    push.dead.clear();
  });

  const http = () => request(app.getHttpServer());
  const as = (token: string) => ({ Authorization: `Bearer ${token}` });

  it('keeps the Google email, saves the survey and hands it back on a new phone', async () => {
    // A guest has no email; linking the same account to Google brings it (lower-cased).
    expect((await http().get('/v1/me').set(as('token-ana')).expect(200)).body.email).toBeNull();
    const survey = {
      name: 'Ana',
      sex: 'FEMALE',
      birthYear: 1994,
      heightCm: 165,
      weightKg: 58.5,
      activity: 'MODERATE',
      exerciseMinWeek: 150,
      climate: 'HOT',
      goalMl: 2650,
      wakeTime: '07:00',
      sleepTime: '23:00',
    };
    await http().patch('/v1/me').set(as('google-ana')).send(survey).expect(200);
    const me = (await http().get('/v1/me').set(as('google-ana')).expect(200)).body;
    expect(me).toMatchObject({ ...survey, email: 'ana@gmail.com', starterPet: null });

    await http().patch('/v1/me').set(as('google-ana')).send({ sex: 'SOMETIMES' }).expect(400);
    await http().patch('/v1/me').set(as('google-ana')).send({ heightCm: 400 }).expect(400);
    await http().patch('/v1/me').set(as('google-ana')).send({ birthYear: new Date().getFullYear() - 2 }).expect(400);
    // Survey answers can be cleared.
    expect((await http().patch('/v1/me').set(as('google-ana')).send({ sex: null, heightCm: null }).expect(200)).body).toMatchObject({ sex: null, heightCm: null });

    // Support finds her by email, masked until revealed.
    const found = (await http().get('/admin/users').query({ q: 'ANA@gmail.com' }).set(as('google-helper')).expect(200)).body;
    expect(found.users).toEqual([expect.objectContaining({ email: 'a***@gmail.com', account: 'google', goalMl: 2650 })]);
    expect((await http().get('/admin/users').query({ account: 'guest' }).set(as('google-helper')).expect(200)).body.total).toBe(0);
    const page = (await http().get(`/admin/users/${found.users[0].id}`).set(as('google-helper')).expect(200)).body;
    expect(page.survey).toMatchObject({ age: new Date().getUTCFullYear() - 1994, weightKg: 58.5, exerciseMinWeek: 150, climate: 'HOT', wakeTime: '07:00' });
    const revealed = (await http().post(`/admin/users/${found.users[0].id}/reveal`).set(as('google-helper')).send({ reason: 'support ticket' }).expect(200)).body;
    expect(revealed.email).toBe('ana@gmail.com');
  });

  it('lets a new account pick one free first buddy', async () => {
    const collection = (await http().get('/v1/pets').set(as('token-bo')).expect(200)).body;
    expect(collection.starterPet).toBeNull();
    expect(collection.pets.filter((p: { starter: boolean }) => p.starter).map((p: { slug: string }) => p.slug)).toEqual(['koi', 'olli', 'froggy', 'bunny', 'kitten', 'duckling']);

    expect(collection).toMatchObject({ active: 'koi' });
    expect(collection.pets.filter((p: { owned: boolean }) => p.owned).map((p: { slug: string }) => p.slug)).toEqual(['koi', 'olli']);
    await http().post('/v1/pets/axolotl/starter').set(as('token-bo')).expect(400);
    await http().post('/v1/pets/nope/starter').set(as('token-bo')).expect(404);
    const picked = (await http().post('/v1/pets/bunny/starter').set(as('token-bo')).expect(200)).body;
    expect(picked).toMatchObject({ starterPet: 'bunny', active: 'bunny', droplets: 0 });
    expect(picked.pets.find((p: { slug: string }) => p.slug === 'bunny').owned).toBe(true);
    // Asking again (a retry) is fine; a second, different free buddy isn't.
    await http().post('/v1/pets/bunny/starter').set(as('token-bo')).expect(200);
    await http().post('/v1/pets/kitten/starter').set(as('token-bo')).expect(409);
    expect((await http().get('/v1/me').set(as('token-bo')).expect(200)).body.starterPet).toBe('bunny');
  });

  it('gives a new phone the history, newest first, page by page', async () => {
    await http().get('/v1/me').set(as('token-cy')).expect(200);
    const id = (await db.query("SELECT id FROM users WHERE firebase_uid = 'cy'")).rows[0].id;
    await db.query(
      `INSERT INTO drink_logs (id, user_id, amount_ml, logged_at, source)
       SELECT gen_random_uuid(), $1, 250, now() - make_interval(mins => n), 'APP' FROM generate_series(1, 520) n`,
      [id],
    );
    await db.query("UPDATE drink_logs SET deleted_at = now() WHERE logged_at = (SELECT max(logged_at) FROM drink_logs)");
    const first = (await http().get('/v1/logs').set(as('token-cy')).expect(200)).body;
    expect(first.logs).toHaveLength(500);
    expect(first.logs[0]).toEqual({ id: expect.any(String), amountMl: 250, loggedAt: expect.any(String), source: 'APP' });
    const rest = (await http().get('/v1/logs').query({ before: first.nextBefore }).set(as('token-cy')).expect(200)).body;
    expect(rest).toMatchObject({ nextBefore: null });
    expect(rest.logs).toHaveLength(19); // 520, less the removed one, less the first page
    // Only your own.
    expect((await http().get('/v1/logs').set(as('token-dee')).expect(200)).body.logs).toEqual([]);
  });

  it('refuses a push token Firebase no longer knows, so the app gets a new one', async () => {
    const token = 'dead-token-1234567890abcdef';
    push.dead.add(token);
    const r = await http().post('/v1/devices').set(as('token-eli')).send({ token }).expect(410);
    expect(r.body.message).toContain('no longer valid');
    expect((await db.query('SELECT count(*)::int AS n FROM devices')).rows[0].n).toBe(0);
    await http().post('/v1/devices').set(as('token-eli')).send({ token: 'fresh-token-1234567890abcdef' }).expect(200);
    expect((await db.query('SELECT count(*)::int AS n FROM devices')).rows[0].n).toBe(1);
  });

  it('daily maintenance makes monthly water-log tables, keeps every row, and tidies up', async () => {
    await http().post('/v1/maintenance/run').expect(403);
    await http().get('/v1/me').set(as('token-fay')).expect(200);
    const id = (await db.query("SELECT id FROM users WHERE firebase_uid = 'fay'")).rows[0].id;
    // A drink from two months ago sits in the catch-all table until its month gets one.
    await db.query(
      `INSERT INTO drink_logs (id, user_id, amount_ml, logged_at, source) VALUES
         (gen_random_uuid(), $1, 300, date_trunc('month', now()) - interval '40 days', 'APP'),
         (gen_random_uuid(), $1, 250, now(), 'APP')`,
      [id],
    );
    await db.query("INSERT INTO devices (user_id, fcm_token, last_seen_at) VALUES ($1, 'old-phone-token-123456789', now() - interval '300 days')", [id]);

    const result = (await http().post('/v1/maintenance/run').set('X-Cron-Token', 'cron-secret').expect(200)).body;
    expect(result.staleDevices).toBe(1);
    const parts = (await db.query("SELECT relname FROM pg_class WHERE relname ~ '^drink_logs_\\d{4}_\\d{2}$' ORDER BY 1")).rows.map((r) => r.relname);
    expect(parts.length).toBeGreaterThanOrEqual(4); // the old month, this one and two ahead
    expect((await db.query('SELECT count(*)::int AS n FROM drink_logs_default')).rows[0].n).toBe(0);
    expect((await db.query('SELECT sum(amount_ml)::int AS ml FROM drink_logs')).rows[0].ml).toBe(550);
    // New drinks land in their month's table; running again creates nothing new.
    await http()
      .post('/v1/logs:batch')
      .set(as('token-fay'))
      .send({ logs: [{ id: '0b1f5d2e-1a2b-4c3d-8e9f-0123456789ab', amountMl: 200, loggedAt: new Date().toISOString(), source: 'APP' }] })
      .expect(200);
    expect((await db.query('SELECT count(*)::int AS n FROM drink_logs_default')).rows[0].n).toBe(0);
    expect((await http().post('/v1/maintenance/run').set('X-Cron-Token', 'cron-secret').expect(200)).body.partitionsCreated).toEqual([]);
  });
});
