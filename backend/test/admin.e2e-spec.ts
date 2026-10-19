import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { randomUUID } from 'node:crypto';
import { Pool } from 'pg';
import request from 'supertest';
import { AppModule } from '../src/app.module';
import { configureApp } from '../src/app.setup';
import { DEFAULT_CONFIG } from '../src/modules/app-config/config-doc';
import { PG_POOL } from '../src/infra/database/database.module';
import { AccountAdmin, TokenVerifier } from '../src/infra/firebase/token-verifier';

/** "token-<name>": admins sign in as <name>@example.com; app users are the uid <name>. */
class FakeVerifier extends TokenVerifier {
  async verify(token: string) {
    if (!token.startsWith('token-')) throw new Error('invalid token');
    const name = token.slice('token-'.length);
    return { uid: name, email: `${name}@example.com`, emailVerified: true };
  }
}

class FakeAccounts extends AccountAdmin {
  revoked: string[] = [];
  deleted: string[] = [];
  async revokeSessions(uid: string) {
    this.revoked.push(uid);
  }
  async deleteAccount(uid: string) {
    this.deleted.push(uid);
  }
}

describe('admin v1: flags, messages, config, users, admins (e2e)', () => {
  let app: INestApplication;
  let db: Pool;
  const accounts = new FakeAccounts();

  beforeAll(async () => {
    const moduleRef = await Test.createTestingModule({ imports: [AppModule] })
      .overrideProvider(TokenVerifier)
      .useValue(new FakeVerifier())
      .overrideProvider(AccountAdmin)
      .useValue(accounts)
      .compile();
    app = configureApp(moduleRef.createNestApplication());
    await app.init();
    db = app.get(PG_POOL);
  });

  afterAll(() => app.close());

  beforeEach(async () => {
    await db.query(
      'TRUNCATE users, drink_logs, audit_log, feature_flags, message_packs, app_config_versions, support_notes, admin_users CASCADE',
    );
    await db.query(
      `INSERT INTO admin_users (email, role) VALUES
       ('owner@example.com', 'owner'), ('boss@example.com', 'admin'), ('helper@example.com', 'support'),
       ('writer@example.com', 'content'), ('analyst@example.com', 'analyst')`,
    );
    await db.query('INSERT INTO app_config_versions (doc, published_at) VALUES ($1, now())', [DEFAULT_CONFIG]);
    accounts.revoked = [];
    accounts.deleted = [];
  });

  const as = (who: string) => ({ Authorization: `Bearer token-${who}` });
  const http = () => request(app.getHttpServer());
  /** Signs a phone user in (creating them) and returns their user id. */
  const appUser = async (uid: string) => {
    await http().get('/v1/me').set(as(uid)).expect(200);
    return (await db.query('SELECT id FROM users WHERE firebase_uid = $1', [uid])).rows[0].id as string;
  };
  const config = (uid: string, headers: Record<string, string> = {}) => http().get('/v1/config').set(as(uid)).set(headers);

  describe('feature flags', () => {
    it('lets admins create and change flags, analysts only look, and needs a reason', async () => {
      await http().post('/admin/flags').set(as('analyst')).send({ key: 'shared_pond', reason: 'try' }).expect(403);
      await http().post('/admin/flags').set(as('boss')).send({ key: 'shared_pond' }).expect(400);
      await http().post('/admin/flags').set(as('boss')).send({ key: 'Shared Pond', reason: 'new feature' }).expect(400);
      const created = await http()
        .post('/admin/flags')
        .set(as('boss'))
        .send({ key: 'shared_pond', description: 'Shared pond', reason: 'new feature' })
        .expect(201);
      expect(created.body).toMatchObject({ key: 'shared_pond', enabled: false, rolloutPct: 0, updatedBy: 'boss@example.com' });
      await http().post('/admin/flags').set(as('boss')).send({ key: 'shared_pond', reason: 'again' }).expect(409);
      await http().get('/admin/flags').set(as('analyst')).expect(200);
      await http().patch('/admin/flags/shared_pond').set(as('analyst')).send({ enabled: true, reason: 'x y z' }).expect(403);
      await http().patch('/admin/flags/shared_pond').set(as('boss')).send({ rules: { countries: ['India'] }, reason: 'target' }).expect(400);
    });

    it('serves flags per user, and the kill switch turns one off for everyone', async () => {
      const tester = await appUser('tester');
      await appUser('someone');
      await http()
        .post('/admin/flags')
        .set(as('owner'))
        .send({ key: 'shared_pond', enabled: true, rolloutPct: 0, rules: { userIds: [tester] }, reason: 'internal test' })
        .expect(201);
      await http().post('/admin/flags').set(as('owner')).send({ key: 'new_look', enabled: true, rolloutPct: 100, rules: { minAppVersion: 5, countries: ['IN'] }, reason: 'launch' }).expect(201);

      expect((await config('tester').expect(200)).body.flags).toEqual({ shared_pond: true, new_look: false });
      expect((await config('someone', { 'x-app-version': '5', 'x-country': 'in' }).expect(200)).body.flags).toEqual({ shared_pond: false, new_look: true });
      expect((await config('someone', { 'x-app-version': '4', 'x-country': 'IN' }).expect(200)).body.flags.new_look).toBe(false);

      await http().patch('/admin/flags/new_look').set(as('boss')).send({ enabled: false, reason: 'crash spike' }).expect(200);
      expect((await config('someone', { 'x-app-version': '5', 'x-country': 'IN' }).expect(200)).body.flags.new_look).toBe(false);

      const audit = await db.query("SELECT action, reason FROM audit_log WHERE target = 'flag:new_look' ORDER BY id");
      expect(audit.rows).toEqual([
        { action: 'flag.create', reason: 'launch' },
        { action: 'flag.kill', reason: 'crash spike' },
      ]);
    });

    it('answers 304 when nothing changed, and records the app version and country', async () => {
      const id = await appUser('phone');
      const first = await config('phone', { 'x-app-version': '7', 'x-country': 'IN' }).expect(200);
      await config('phone').set('If-None-Match', first.headers.etag).expect(304);
      const user = await db.query('SELECT app_version, country, last_seen_at FROM users WHERE id = $1', [id]);
      expect(user.rows[0]).toMatchObject({ app_version: 7, country: 'IN' });
      expect(user.rows[0].last_seen_at).not.toBeNull();
    });

    it('targets where users live: their pick, else their time zone, not the language setting', async () => {
      const id = await appUser('priya');
      await http().post('/admin/flags').set(as('owner')).send({ key: 'india_offer', enabled: true, rolloutPct: 100, rules: { countries: ['IN'] }, reason: 'launch' }).expect(201);
      const offer = async () => (await config('priya', { 'x-country': 'US' }).expect(200)).body.flags.india_offer;
      const stored = async () => (await db.query('SELECT country, country_source FROM users WHERE id = $1', [id])).rows[0];

      // A phone in India whose language is English (United States).
      await http().patch('/v1/me').set(as('priya')).send({ tz: 'Asia/Calcutta' }).expect(200);
      expect(await offer()).toBe(true);
      expect(await stored()).toEqual({ country: 'IN', country_source: 'DETECTED' });
      // A time zone with no country: what the phone reports.
      await http().patch('/v1/me').set(as('priya')).send({ tz: 'UTC' }).expect(200);
      expect(await offer()).toBe(false);
      expect((await stored()).country).toBe('US');

      // Picked in the app: neither the phone nor the time zone changes it any more.
      expect((await http().patch('/v1/me').set(as('priya')).send({ country: 'IN' }).expect(200)).body).toMatchObject({ country: 'IN', countryChosen: true });
      expect(await offer()).toBe(true);
      await http().patch('/v1/me').set(as('priya')).send({ tz: 'America/New_York' }).expect(200);
      expect(await offer()).toBe(true);
      expect(await stored()).toEqual({ country: 'IN', country_source: 'USER' });
      expect((await http().get(`/admin/users/${id}`).set(as('boss')).expect(200)).body).toMatchObject({ country: 'IN', countryChosen: true });

      await http().patch('/v1/me').set(as('priya')).send({ country: 'India' }).expect(400);
      await http().patch('/v1/me').set(as('priya')).send({ country: null }).expect(400);
      expect((await http().get('/v1/me').set(as('priya')).expect(200)).body.country).toBe('IN');
    });
  });

  describe('message packs', () => {
    it('lets the content team add lines, blocks shaming ones, and sends active lines to phones', async () => {
      await appUser('phone');
      await http().post('/admin/messages').set(as('helper')).send({ mood: 'HAPPY', text: 'Hi!' }).expect(403);
      const line = await http().post('/admin/messages').set(as('writer')).send({ mood: 'HAPPY', kind: 'reminder', text: 'Glug glug, friend!' }).expect(201);
      await http().post('/admin/messages').set(as('writer')).send({ mood: 'HAPPY', text: "Don't be lazy, drink!" }).expect(400);
      await http().post('/admin/messages').set(as('writer')).send({ mood: 'GRUMPY', text: 'Hmm.' }).expect(400);
      await http().post('/admin/messages').set(as('writer')).send({ kind: 'bubble', mood: 'HAPPY', text: 'This line is much too long for a speech bubble' }).expect(400);
      await http().post('/admin/messages').set(as('writer')).send({ kind: 'sassy', text: 'Again? 👀' }).expect(201);
      await http().post('/admin/messages').set(as('writer')).send({ kind: 'reminder', mood: 'HAPPY', locale: 'hi', text: 'पानी पीने का समय!' }).expect(201);

      let body = (await config('phone').expect(200)).body;
      expect(body.messages.reminder.HAPPY).toEqual([{ text: 'Glug glug, friend!', weight: 1 }]);
      expect(body.messages.sassy).toEqual([{ text: 'Again? 👀', weight: 1 }]);
      body = (await config('phone', { 'accept-language': 'hi-IN,hi;q=0.9' }).expect(200)).body;
      expect(body.messages.reminder.HAPPY).toEqual([{ text: 'पानी पीने का समय!', weight: 1 }]);

      await http().patch(`/admin/messages/${line.body.id}`).set(as('writer')).send({ active: false }).expect(200);
      body = (await config('phone').expect(200)).body;
      expect(body.messages.reminder.HAPPY).toBeUndefined();
    });
  });

  describe('app config', () => {
    it('saves a draft without changing phones, then publishes and rolls back', async () => {
      await appUser('phone');
      await http().post('/admin/config/versions').set(as('boss')).send({ doc: { ...DEFAULT_CONFIG, colour: 'red' } }).expect(400);
      const draft = await http()
        .post('/admin/config/versions')
        .set(as('boss'))
        .send({ doc: { ...DEFAULT_CONFIG, minSupportedVersion: 9, maintenance: { enabled: true, message: 'Back at 5 PM' } }, note: 'force update' })
        .expect(201);
      expect((await config('phone').expect(200)).body.config.minSupportedVersion).toBe(1);

      await http().post('/admin/config/publish').set(as('boss')).send({ versionId: draft.body.id }).expect(400); // reason required
      await http().post('/admin/config/publish').set(as('writer')).send({ versionId: draft.body.id, reason: 'go' }).expect(403);
      const published = await http().post('/admin/config/publish').set(as('boss')).send({ versionId: draft.body.id, reason: 'old builds crash' }).expect(200);
      expect(published.body.liveId).toBe(draft.body.id);
      const live = (await config('phone').expect(200)).body.config;
      expect(live).toMatchObject({ minSupportedVersion: 9, maintenance: { enabled: true, message: 'Back at 5 PM' } });

      const first = published.body.versions.find((v: { id: string }) => v.id !== draft.body.id);
      await http().post('/admin/config/publish').set(as('boss')).send({ versionId: first.id, reason: 'roll back' }).expect(200);
      expect((await config('phone').expect(200)).body.config.minSupportedVersion).toBe(1);
    });
  });

  describe('users', () => {
    it('finds users with masked names and reveals them only with a logged reason', async () => {
      const id = await appUser('vikas');
      await db.query("UPDATE users SET name = 'Vikas' WHERE id = $1", [id]);
      await http().get('/admin/users').set(as('writer')).expect(403);
      const found = await http().get('/admin/users').query({ q: 'vik' }).set(as('helper')).expect(200);
      expect(found.body.total).toBe(1);
      expect(found.body.users[0]).toMatchObject({ id, name: 'V****' });
      expect((await http().get('/admin/users').query({ q: id }).set(as('helper')).expect(200)).body.users).toHaveLength(1);
      expect((await http().get('/admin/users').query({ q: 'vikas' }).set(as('helper')).expect(200)).body.users[0].id).toBe(id); // firebase uid

      await http().post(`/admin/users/${id}/reveal`).set(as('helper')).send({}).expect(400);
      const revealed = await http().post(`/admin/users/${id}/reveal`).set(as('helper')).send({ reason: 'ticket 42' }).expect(200);
      expect(revealed.body.name).toBe('Vikas');
      const detail = await http().get(`/admin/users/${id}`).set(as('helper')).expect(200);
      expect(detail.body.history[0]).toMatchObject({ action: 'user.reveal', reason: 'ticket 42', admin: 'helper@example.com' });
      await http().get('/admin/users/not-a-uuid').set(as('helper')).expect(404);
    });

    it('suspends (the app is locked out) and unsuspends, with notes', async () => {
      const id = await appUser('troll');
      await http().post(`/admin/users/${id}/actions`).set(as('helper')).send({ action: 'suspend' }).expect(400);
      await http().post(`/admin/users/${id}/actions`).set(as('helper')).send({ action: 'suspend', reason: 'nudge spam' }).expect(200);
      await config('troll').expect(403);
      await http().post(`/admin/users/${id}/notes`).set(as('helper')).send({ text: 'Warned by email' }).expect(201);
      const back = await http().post(`/admin/users/${id}/actions`).set(as('helper')).send({ action: 'unsuspend', reason: 'appeal ok' }).expect(200);
      expect(back.body).toMatchObject({ status: 'active', notes: [{ text: 'Warned by email', admin: 'helper@example.com' }] });
      await config('troll').expect(200);
      await http().post(`/admin/users/${id}/actions`).set(as('helper')).send({ action: 'force-logout', reason: 'lost phone' }).expect(200);
      expect(accounts.revoked).toEqual(['troll']);
    });

    it('deletes an account and its data; support may not', async () => {
      const id = await appUser('leaving');
      await http()
        .post('/v1/logs:batch')
        .set(as('leaving'))
        .send({ logs: [{ id: randomUUID(), amountMl: 250, loggedAt: new Date().toISOString(), source: 'APP' }] })
        .expect(200);
      await http().post(`/admin/users/${id}/actions`).set(as('helper')).send({ action: 'delete', reason: 'asked by email' }).expect(403);
      await http().post(`/admin/users/${id}/actions`).set(as('boss')).send({ action: 'delete', reason: 'asked by email' }).expect(200);
      expect((await db.query('SELECT 1 FROM users WHERE id = $1', [id])).rowCount).toBe(0);
      expect((await db.query('SELECT 1 FROM drink_logs WHERE user_id = $1', [id])).rowCount).toBe(0);
      expect(accounts.deleted).toEqual(['leaving']);
      expect((await db.query("SELECT action FROM audit_log WHERE target = $1", [`user:${id}`])).rows).toEqual([{ action: 'user.delete' }]);
    });
  });

  describe('the app user themselves', () => {
    it('reads and updates the profile, and can delete the account', async () => {
      await appUser('me');
      const updated = await http()
        .patch('/v1/me')
        .set(as('me'))
        .send({ goalMl: 2600, wakeTime: '07:00', sleepTime: '23:00', weightKg: 70.5, activity: 'HIGH', overlayMode: 'ALWAYS_PEEK', tz: 'Asia/Kolkata' })
        .expect(200);
      expect(updated.body).toMatchObject({ goalMl: 2600, wakeTime: '07:00', sleepTime: '23:00', weightKg: 70.5, activity: 'HIGH', overlayMode: 'ALWAYS_PEEK' });
      await http().patch('/v1/me').set(as('me')).send({ wakeTime: '7am' }).expect(400);
      await http().patch('/v1/me').set(as('me')).send({ tz: 'Mars/Olympus' }).expect(400);
      // Android still says Asia/Calcutta; it's stored under the name every database knows.
      expect((await http().patch('/v1/me').set(as('me')).send({ tz: 'Asia/Calcutta' }).expect(200)).body.tz).toBe('Asia/Kolkata');
      await http().patch('/v1/me').set(as('me')).send({ goalMl: null }).expect(200);
      await http().delete('/v1/me').set(as('me')).expect(200);
      expect(accounts.deleted).toEqual(['me']);
      expect((await db.query("SELECT 1 FROM users WHERE firebase_uid = 'me'")).rowCount).toBe(0);
    });
  });

  describe('admins and audit', () => {
    it('only owners manage admins, and there is always an owner', async () => {
      await http().get('/admin/admins').set(as('boss')).expect(403);
      const added = await http().post('/admin/admins').set(as('owner')).send({ email: 'New@Example.com', role: 'support' }).expect(201);
      expect(added.body.map((a: { email: string }) => a.email)).toContain('new@example.com');
      await http().post('/admin/admins').set(as('owner')).send({ email: 'new@example.com', role: 'support' }).expect(409);
      const owner = added.body.find((a: { email: string }) => a.email === 'owner@example.com');
      await http().patch(`/admin/admins/${owner.id}`).set(as('owner')).send({ role: 'admin' }).expect(400);
      await http().delete(`/admin/admins/${owner.id}`).set(as('owner')).expect(400);

      const newbie = added.body.find((a: { email: string }) => a.email === 'new@example.com');
      await http().get('/admin/me').set(as('new')).expect(200);
      await http().delete(`/admin/admins/${newbie.id}`).set(as('owner')).expect(200);
      await http().get('/admin/me').set(as('new')).expect(403);
      // Adding them again brings them back.
      await http().post('/admin/admins').set(as('owner')).send({ email: 'new@example.com', role: 'content' }).expect(201);
      expect((await http().get('/admin/me').set(as('new')).expect(200)).body.role).toBe('content');

      const audit = await http().get('/admin/audit').query({ action: 'admin.' }).set(as('owner')).expect(200);
      expect(audit.body.map((e: { action: string }) => e.action)).toEqual(['admin.add', 'admin.remove', 'admin.add']);
    });
  });

  describe('public pages', () => {
    it('serves the health check, privacy policy and account deletion page', async () => {
      expect((await http().get('/healthz').expect(200)).body).toEqual({ ok: true });
      expect((await http().get('/health').expect(200)).body).toEqual({ ok: true });
      expect((await http().get('/').expect(200)).body).toMatchObject({ service: 'Water Buddy API', ok: true });
      const privacy = await http().get('/privacy').expect(200);
      expect(privacy.headers['content-type']).toMatch('text/html');
      expect(privacy.text).toContain('Delete my account and data');
      process.env.SUPPORT_EMAIL = 'help@example.com';
      const deletion = await http().get('/delete-account').expect(200);
      expect(deletion.text).toContain('mailto:help@example.com');
      // Play asks for a way to delete without the app, for both kinds of account.
      expect(deletion.text).toContain('write from that Google address');
      expect(deletion.text).toContain('Support ID');
      delete process.env.SUPPORT_EMAIL;
    });
  });

  describe('dashboard', () => {
    it('counts users and activity for analysts', async () => {
      await appUser('a');
      await appUser('b');
      await http()
        .post('/v1/logs:batch')
        .set(as('a'))
        .send({ logs: [{ id: randomUUID(), amountMl: 500, loggedAt: new Date().toISOString(), source: 'APP' }] })
        .expect(200);
      await http().get('/admin/dashboard').set(as('helper')).expect(403);
      const res = await http().get('/admin/dashboard').set(as('analyst')).expect(200);
      expect(res.body).toMatchObject({ totalUsers: 2, newUsers7d: 2, activeToday: 1, active7d: 1, averageMlToday: 500 });
      expect(res.body.series).toHaveLength(30);
      expect(res.body.series[29]).toMatchObject({ activeUsers: 1, newUsers: 2, logs: 1, ml: 500 });
    });
  });
});
