import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { randomUUID } from 'node:crypto';
import { Pool } from 'pg';
import request from 'supertest';
import { AppModule } from '../src/app.module';
import { configureApp } from '../src/app.setup';
import { PG_POOL } from '../src/infra/database/database.module';
import { TokenVerifier } from '../src/infra/firebase/token-verifier';
import { REDIS } from '../src/infra/redis/redis.module';

/** "token-<uid>" is a valid token for <uid>; anything else is rejected. */
class FakeVerifier extends TokenVerifier {
  async verify(token: string) {
    if (!token.startsWith('token-')) throw new Error('invalid token');
    return { uid: token.slice('token-'.length) };
  }
}

describe('auth + drink log sync (e2e, real Postgres)', () => {
  let app: INestApplication;
  let db: Pool;

  beforeAll(async () => {
    const moduleRef = await Test.createTestingModule({ imports: [AppModule] })
      .overrideProvider(TokenVerifier)
      .useValue(new FakeVerifier())
      .overrideProvider(REDIS)
      .useValue({ quit: async () => undefined })
      .compile();
    app = configureApp(moduleRef.createNestApplication());
    await app.init();
    db = app.get(PG_POOL);
  });

  afterAll(() => app.close());

  beforeEach(() => db.query('TRUNCATE users, drink_logs CASCADE'));

  const as = (uid: string) => ({ Authorization: `Bearer token-${uid}` });
  const log = (overrides: Record<string, unknown> = {}) => ({
    id: randomUUID(),
    amountMl: 250,
    loggedAt: new Date().toISOString(),
    source: 'APP',
    ...overrides,
  });
  const sync = (uid: string, logs: unknown[]) =>
    request(app.getHttpServer()).post('/v1/logs:batch').set(as(uid)).send({ logs });
  const rows = async (id: string) =>
    (await db.query('SELECT amount_ml, deleted_at, user_id FROM drink_logs WHERE id = $1', [id])).rows;

  describe('auth', () => {
    it('rejects requests without a valid token', async () => {
      await request(app.getHttpServer()).post('/v1/logs:batch').send({ logs: [] }).expect(401);
      await request(app.getHttpServer())
        .post('/v1/logs:batch')
        .set({ Authorization: 'Bearer forged' })
        .send({ logs: [] })
        .expect(401);
    });

    it('creates the user once and records a valid time zone', async () => {
      const first = await request(app.getHttpServer()).post('/v1/auth/session').set(as('alice')).send({ tz: 'Asia/Kolkata' }).expect(200);
      const again = await request(app.getHttpServer()).post('/v1/auth/session').set(as('alice')).send({ tz: 'Not/AZone' }).expect(200);

      expect(again.body.userId).toBe(first.body.userId);
      const { rows: users } = await db.query('SELECT tz FROM users WHERE firebase_uid = $1', ['alice']);
      expect(users).toEqual([{ tz: 'Asia/Kolkata' }]);
    });

    it('creates the user on first sync even without a session call', async () => {
      await sync('bob', [log()]).expect(200);
      const { rowCount } = await db.query('SELECT 1 FROM users WHERE firebase_uid = $1', ['bob']);
      expect(rowCount).toBe(1);
    });

    it('blocks suspended accounts', async () => {
      await sync('carol', []).expect(200);
      await db.query("UPDATE users SET status = 'suspended' WHERE firebase_uid = 'carol'");
      await sync('carol', [log()]).expect(403);
    });
  });

  describe('logs:batch', () => {
    it('is idempotent: retrying the same batch stores each drink once', async () => {
      const batch = [log(), log({ amountMl: 500, source: 'NOTIFICATION' })];

      const first = await sync('alice', batch).expect(200);
      const retry = await sync('alice', batch).expect(200);

      expect(first.body.accepted.sort()).toEqual(batch.map((l) => l.id).sort());
      expect(retry.body.accepted.sort()).toEqual(batch.map((l) => l.id).sort());
      const { rows: all } = await db.query('SELECT count(*)::int AS n, sum(amount_ml)::int AS total FROM drink_logs');
      expect(all[0]).toEqual({ n: 2, total: 750 });
    });

    it('syncs a removal as a tombstone and clears it when the drink is restored', async () => {
      const drink = log();
      await sync('alice', [drink]).expect(200);

      await sync('alice', [{ ...drink, deleted: true }]).expect(200);
      expect((await rows(drink.id))[0].deleted_at).not.toBeNull();

      await sync('alice', [{ ...drink, deleted: false }]).expect(200);
      expect((await rows(drink.id))[0].deleted_at).toBeNull();
    });

    it("never lets one user overwrite another user's drink", async () => {
      const drink = log();
      await sync('alice', [drink]).expect(200);

      const res = await sync('mallory', [{ ...drink, amountMl: 5000 }]).expect(200);

      expect(res.body).toEqual({ accepted: [], rejected: [drink.id] });
      const stored = await rows(drink.id);
      expect(stored).toHaveLength(1);
      expect(stored[0].amount_ml).toBe(250);
    });

    it('rejects impossible timestamps but keeps the rest of the batch', async () => {
      const good = log();
      const future = log({ loggedAt: new Date(Date.now() + 3 * 86_400_000).toISOString() });
      const ancient = log({ loggedAt: '2020-01-01T00:00:00Z' });

      const res = await sync('alice', [good, future, ancient]).expect(200);

      expect(res.body.accepted).toEqual([good.id]);
      expect(res.body.rejected.sort()).toEqual([future.id, ancient.id].sort());
    });

    it('keeps the last copy when a batch repeats an id', async () => {
      const drink = log();
      const res = await sync('alice', [drink, { ...drink, amountMl: 300 }]).expect(200);

      expect(res.body.accepted).toEqual([drink.id]);
      expect((await rows(drink.id))[0].amount_ml).toBe(300);
    });

    it.each([
      ['an amount of 0', { amountMl: 0 }],
      ['an amount over 5 L', { amountMl: 5001 }],
      ['a non-UUID id', { id: '42' }],
      ['an unknown source', { source: 'HACK' }],
      ['a non-ISO time', { loggedAt: 'yesterday' }],
    ])('returns 400 for %s', async (_, bad) => {
      await sync('alice', [log(bad)]).expect(400);
    });

    it('returns 400 for oversized batches', async () => {
      await sync('alice', Array.from({ length: 501 }, () => log())).expect(400);
    });
  });
});
