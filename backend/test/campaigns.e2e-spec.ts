import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { Pool } from 'pg';
import request from 'supertest';
import { AppModule } from '../src/app.module';
import { configureApp } from '../src/app.setup';
import { PG_POOL } from '../src/infra/database/database.module';
import { AccountAdmin, TokenVerifier } from '../src/infra/firebase/token-verifier';
import { REDIS } from '../src/infra/redis/redis.module';
import { PushMessage, PushSender } from '../src/modules/notifications/push';

class FakeVerifier extends TokenVerifier {
  async verify(token: string) {
    if (!token.startsWith('token-')) throw new Error('invalid token');
    const name = token.slice('token-'.length);
    return { uid: name, email: `${name}@example.com`, emailVerified: true };
  }
}

/** Records pushes instead of sending them; tokens in `dead` come back as uninstalled. */
class FakePush extends PushSender {
  sent: { tokens: string[]; message: PushMessage }[] = [];
  dead = new Set<string>();

  async send(tokens: string[], message: PushMessage) {
    this.sent.push({ tokens: [...tokens].sort(), message });
    return tokens.filter((t) => this.dead.has(t));
  }
}

describe('campaigns (e2e)', () => {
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
      .overrideProvider(REDIS)
      .useValue({ quit: async () => undefined })
      .compile();
    app = configureApp(moduleRef.createNestApplication());
    await app.init();
    db = app.get(PG_POOL);
  });

  afterAll(() => app.close());

  const as = (who: string) => ({ Authorization: `Bearer token-${who}` });
  const http = () => request(app.getHttpServer());
  const ids: Record<string, string> = {};

  /** A user in [country]; with a phone that gets pushes unless [phone] is false. */
  const person = async (uid: string, country: string, phone = true) => {
    await http().get('/v1/me').set(as(uid)).expect(200);
    const { rows } = await db.query('UPDATE users SET country = $2 WHERE firebase_uid = $1 RETURNING id', [uid, country]);
    if (phone) await db.query('INSERT INTO devices (user_id, fcm_token) VALUES ($1, $2)', [rows[0].id, `fcm-${uid}`]);
    ids[uid] = rows[0].id;
  };

  beforeEach(async () => {
    await db.query('TRUNCATE users, devices, campaigns, notification_sends, audit_log, admin_users, subscriptions, promo_entitlements CASCADE');
    await db.query(
      "INSERT INTO admin_users (email, role) VALUES ('boss@example.com', 'admin'), ('writer@example.com', 'content'), ('helper@example.com', 'support')",
    );
    push.sent = [];
    push.dead.clear();
    await person('ana', 'IN');
    await person('bob', 'US');
    await person('cara', 'IN', false);
    await person('dan', 'IN');
    await person('eve', 'IN');
    await db.query("UPDATE users SET status = 'suspended' WHERE firebase_uid = 'eve'");
    // Dan already got two campaigns this week.
    await db.query("INSERT INTO notification_sends (user_id, source, template_or_campaign_id) VALUES ($1, 'campaign', 900), ($1, 'campaign', 901)", [ids.dan]);
  });

  const create = (who: string, body: object) => http().post('/admin/campaigns').set(as(who)).send(body);
  const india = { title: 'New buddy in the Shop! 🐸', body: 'Froggy just hopped in. Come say hi!', link: 'shop', audience: { countries: ['in'] } };

  it('writes, estimates, tests and sends a campaign to the right people, once', async () => {
    await create('helper', india).expect(403);
    await create('writer', { ...india, body: 'Your buddy is sick of waiting' }).expect(400);
    await create('writer', { ...india, link: 'settings' }).expect(400);
    await create('writer', { ...india, title: 'x'.repeat(61) }).expect(400);
    const c = (await create('writer', india).expect(201)).body;
    expect(c).toMatchObject({ status: 'draft', audience: { countries: ['IN'] }, link: 'shop', sent: 0, createdBy: 'writer@example.com' });

    // Ana, Cara and Dan match (Eve is suspended); Cara has no phone; Dan is at the weekly limit.
    const estimate = (await http().post('/admin/campaigns/estimate').set(as('writer')).send({ audience: india.audience }).expect(200)).body;
    expect(estimate).toEqual({ matched: 3, reachable: 2, will_get: 1, weeklyLimit: 2 });

    // A test goes to one phone, found by its Support ID, and doesn't count.
    await http().post(`/admin/campaigns/${c.id}/test`).set(as('writer')).send({ user: 'bob' }).expect(200);
    await http().post(`/admin/campaigns/${c.id}/test`).set(as('writer')).send({ user: 'cara' }).expect(400);
    expect(push.sent).toEqual([
      { tokens: ['fcm-bob'], message: { title: india.title, body: india.body, data: { type: 'campaign', campaignId: c.id, link: 'shop' } } },
    ]);

    const sent = (await http().post(`/admin/campaigns/${c.id}/send`).set(as('writer')).expect(200)).body;
    expect(sent).toMatchObject({ status: 'sent', sent: 1, skipped: 2, failed: 0 });
    expect(push.sent[1].tokens).toEqual(['fcm-ana']);
    await http().post(`/admin/campaigns/${c.id}/send`).set(as('writer')).expect(409);
    await http().patch(`/admin/campaigns/${c.id}`).set(as('writer')).send({ title: 'Changed' }).expect(409);

    // Ana taps it.
    await http().post(`/v1/campaigns/${c.id}/opened`).set(as('ana')).expect(200);
    await http().post(`/v1/campaigns/${c.id}/opened`).set(as('ana')).expect(200);
    expect((await http().get('/admin/campaigns').set(as('boss')).expect(200)).body[0]).toMatchObject({ id: c.id, opened: 1 });
  });

  it('sends scheduled campaigns from the scheduler, keeps the weekly limit, and forgets uninstalled phones', async () => {
    const c = (await create('writer', { title: 'Hydration tip', body: 'A glass with every meal adds up!', audience: {} }).expect(201)).body;
    await http().post(`/admin/campaigns/${c.id}/schedule`).set(as('writer')).send({ at: new Date(Date.now() - 3_600_000).toISOString() }).expect(400);
    const at = new Date(Date.now() + 3_600_000).toISOString();
    expect((await http().post(`/admin/campaigns/${c.id}/schedule`).set(as('writer')).send({ at }).expect(200)).body.status).toBe('scheduled');

    await http().post('/v1/campaigns/run').set('X-Cron-Token', 'cron-secret').expect(200);
    expect(push.sent).toEqual([]); // not time yet

    await db.query("UPDATE campaigns SET scheduled_at = now() - interval '1 minute'");
    push.dead.add('fcm-bob'); // Bob uninstalled the app
    await http().post('/v1/campaigns/run').expect(403);
    await http().post('/v1/campaigns/run').set('X-Cron-Token', 'cron-secret').expect(200);

    // Everyone active: Ana and Bob get it (Bob's phone is gone), Cara has no phone, Dan is at the limit.
    const done = (await http().get(`/admin/campaigns/${c.id}`).set(as('writer')).expect(200)).body;
    expect(done).toMatchObject({ status: 'sent', sent: 1, failed: 1, skipped: 2 });
    expect(push.sent[0].tokens).toEqual(['fcm-ana', 'fcm-bob']);
    expect((await db.query("SELECT 1 FROM devices WHERE fcm_token = 'fcm-bob'")).rows).toHaveLength(0);

    // Running again sends nothing more.
    await http().post('/v1/campaigns/run').set('X-Cron-Token', 'cron-secret').expect(200);
    expect(push.sent).toHaveLength(1);
  });

  it('cancels, and only deletes drafts and cancelled campaigns', async () => {
    const c = (await create('writer', india).expect(201)).body;
    await http().post(`/admin/campaigns/${c.id}/cancel`).set(as('writer')).expect(409);
    await http().post(`/admin/campaigns/${c.id}/schedule`).set(as('writer')).send({ at: new Date(Date.now() + 86_400_000).toISOString() }).expect(200);
    expect((await http().post(`/admin/campaigns/${c.id}/cancel`).set(as('writer')).expect(200)).body.status).toBe('canceled');
    await db.query("UPDATE campaigns SET scheduled_at = now() - interval '1 minute'");
    await http().post('/v1/campaigns/run').set('X-Cron-Token', 'cron-secret').expect(200);
    expect(push.sent).toEqual([]);
    await http().delete(`/admin/campaigns/${c.id}`).set(as('writer')).expect(200);

    const sent = (await create('writer', india).expect(201)).body;
    await http().post(`/admin/campaigns/${sent.id}/send`).set(as('writer')).expect(200);
    await http().delete(`/admin/campaigns/${sent.id}`).set(as('writer')).expect(409);
    const actions = (await db.query("SELECT action FROM audit_log WHERE action LIKE 'campaign.%' ORDER BY id")).rows.map((r) => r.action);
    expect(actions).toEqual(['campaign.create', 'campaign.schedule', 'campaign.cancel', 'campaign.delete', 'campaign.create', 'campaign.send']);
  });
});
