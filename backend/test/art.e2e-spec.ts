import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { Pool } from 'pg';
import request from 'supertest';

// Local disk storage in a throwaway folder; set before the app module is loaded.
const storageDir = mkdtempSync(join(tmpdir(), 'wb-art-'));
process.env.STORAGE_DRIVER = 'local';
process.env.LOCAL_STORAGE_DIR = storageDir;
delete process.env.ASSET_PUBLIC_BASE_URL;

import { AppModule } from '../src/app.module';
import { configureApp } from '../src/app.setup';
import { PG_POOL } from '../src/infra/database/database.module';
import { TokenVerifier } from '../src/infra/firebase/token-verifier';
import { REDIS } from '../src/infra/redis/redis.module';

/** "token-<name>" signs in as <name>@example.com (verified); "unverified-<name>" has an unverified email. */
class FakeVerifier extends TokenVerifier {
  async verify(token: string) {
    const [kind, name] = token.split('-');
    if (kind === 'token') return { uid: name, email: `${name}@example.com`, emailVerified: true };
    if (kind === 'unverified') return { uid: name, email: `${name}@example.com`, emailVerified: false };
    throw new Error('invalid token');
  }
}

/** Minimal PNG header with the given size (enough for type and size detection). */
function png(width: number, height: number, padTo = 64): Buffer {
  const b = Buffer.alloc(Math.max(padTo, 33));
  Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]).copy(b, 0);
  b.writeUInt32BE(13, 8);
  b.write('IHDR', 12, 'ascii');
  b.writeUInt32BE(width, 16);
  b.writeUInt32BE(height, 20);
  b[padTo - 1] = Math.floor(Math.random() * 255); // make each call's bytes unique
  return b;
}

describe('artwork managed from the admin panel (e2e)', () => {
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

  afterAll(async () => {
    await app.close();
    rmSync(storageDir, { recursive: true, force: true });
  });

  beforeEach(async () => {
    await db.query('TRUNCATE art_live, art_versions, audit_log, admin_users CASCADE');
    await db.query(
      `INSERT INTO admin_users (email, role) VALUES
       ('owner@example.com', 'owner'), ('artist@example.com', 'content'), ('analyst@example.com', 'analyst')`,
    );
  });

  const as = (who: string) => ({ Authorization: `Bearer token-${who}` });
  const http = () => request(app.getHttpServer());
  const upload = (who: string, slot: string, file: Buffer, name = 'art.png') =>
    http().post(`/admin/art/${slot}/versions`).set(as(who)).attach('file', file, name);

  describe('access', () => {
    it('rejects people who are not on the admin list or have no verified email', async () => {
      await http().get('/admin/art').expect(401);
      await http().get('/admin/art').set(as('stranger')).expect(403);
      await http().get('/admin/art').set({ Authorization: 'Bearer unverified-owner' }).expect(403);
    });

    it('tells the panel who is signed in', async () => {
      const res = await http().get('/admin/me').set(as('artist')).expect(200);
      expect(res.body).toEqual({ email: 'artist@example.com', role: 'content' });
    });

    it('allows the admin panel origin to call the API', async () => {
      const res = await http().get('/v1/art/manifest').set('Origin', 'http://localhost:3001').expect(200);
      expect(res.headers['access-control-allow-origin']).toBe('http://localhost:3001');
      const other = await http().get('/v1/art/manifest').set('Origin', 'https://evil.example').expect(200);
      expect(other.headers['access-control-allow-origin']).toBeUndefined();
    });

    it('lets owners and content editors in, but not analysts', async () => {
      await http().get('/admin/art').set(as('owner')).expect(200);
      await http().get('/admin/art').set(as('artist')).expect(200);
      await http().get('/admin/art').set(as('analyst')).expect(403);
    });
  });

  describe('uploads', () => {
    it('stores a PNG as a new version with its size', async () => {
      const res = await upload('artist', 'olli.avatar.happy', png(192, 192)).expect(201);
      expect(res.body).toMatchObject({ slot: 'olli.avatar.happy', contentType: 'image/png', width: 192, height: 192 });
      expect(res.body.url).toMatch(/^\/v1\/art\/files\/art\/olli\.avatar\.happy\/[0-9a-f]{64}\.png$/);
    });

    it('accepts a Rive file only in the Rive slot', async () => {
      const riv = Buffer.concat([Buffer.from('RIVE'), Buffer.alloc(60, 1)]);
      await upload('artist', 'olli.rive', riv, 'olli.riv').expect(201);
      await upload('artist', 'olli.rive', png(512, 512)).expect(400);
      await upload('artist', 'olli.avatar.happy', riv, 'olli.riv').expect(400);
    });

    it('identifies files by their bytes, not their name', async () => {
      await upload('artist', 'olli.avatar.happy', Buffer.from('<html>not an image</html>'), 'looks-like.png').expect(400);
    });

    it('enforces the size limit per slot', async () => {
      await upload('artist', 'olli.avatar.happy', png(192, 192, 1024 * 1024 + 10)).expect(400);
    });

    it('returns the existing version when the same file is uploaded again', async () => {
      const file = png(192, 192);
      const first = await upload('artist', 'olli.avatar.sleepy', file).expect(201);
      const again = await upload('artist', 'olli.avatar.sleepy', file).expect(201);
      expect(again.body.id).toBe(first.body.id);
    });

    it('rejects unknown slots', async () => {
      await upload('artist', 'app.icon', png(432, 432)).expect(404);
    });
  });

  describe('publishing and the app manifest', () => {
    it('publishes, serves and rolls back artwork', async () => {
      const empty = await http().get('/v1/art/manifest').expect(200);
      expect(empty.body.assets).toEqual({});

      const v1 = (await upload('artist', 'olli.avatar.thirsty', png(192, 192)).expect(201)).body;
      const v2 = (await upload('artist', 'olli.avatar.thirsty', png(192, 192)).expect(201)).body;

      await http().post('/admin/art/olli.avatar.thirsty/publish').set(as('artist')).send({ versionId: v2.id }).expect(200);
      const live = await http().get('/v1/art/manifest').expect(200);
      expect(live.body.assets['olli.avatar.thirsty']).toMatchObject({ sha256: v2.sha256, contentType: 'image/png', width: 192 });

      // The app downloads the file from the URL in the manifest.
      const file = await http().get(live.body.assets['olli.avatar.thirsty'].url).expect(200);
      expect(file.headers['content-type']).toBe('image/png');
      expect(file.headers['cache-control']).toContain('immutable');

      // Nothing changed: 304 for the app's cached copy.
      await http().get('/v1/art/manifest').set('If-None-Match', live.headers.etag).expect(304);

      // Roll back to v1.
      await http().post('/admin/art/olli.avatar.thirsty/publish').set(as('owner')).send({ versionId: v1.id }).expect(200);
      const rolledBack = await http().get('/v1/art/manifest').set('If-None-Match', live.headers.etag).expect(200);
      expect(rolledBack.body.assets['olli.avatar.thirsty'].sha256).toBe(v1.sha256);

      // Unpublish: the app goes back to its built-in art.
      await http().delete('/admin/art/olli.avatar.thirsty/live').set(as('artist')).expect(200);
      expect((await http().get('/v1/art/manifest').expect(200)).body.assets).toEqual({});
    });

    it("won't publish a version from another slot", async () => {
      const v = (await upload('artist', 'olli.avatar.happy', png(192, 192)).expect(201)).body;
      await http().post('/admin/art/olli.avatar.sleepy/publish').set(as('artist')).send({ versionId: v.id }).expect(404);
    });

    it('records uploads and publishes in the audit log', async () => {
      const v = (await upload('artist', 'olli.avatar.happy', png(192, 192)).expect(201)).body;
      await http().post('/admin/art/olli.avatar.happy/publish').set(as('artist')).send({ versionId: v.id }).expect(200);
      const { rows } = await db.query(
        `SELECT l.action, l.target, a.email FROM audit_log l JOIN admin_users a ON a.id = l.admin_id ORDER BY l.id`,
      );
      expect(rows).toEqual([
        { action: 'art.upload', target: 'olli.avatar.happy', email: 'artist@example.com' },
        { action: 'art.publish', target: 'olli.avatar.happy', email: 'artist@example.com' },
      ]);
    });

    it('only serves files that were uploaded', async () => {
      await http().get(`/v1/art/files/art/olli.avatar.happy/${'a'.repeat(64)}.png`).expect(404);
      await http().get('/v1/art/files/art/../../package.json').expect(404);
      await http().get('/v1/art/files/art%2F..%2F..%2Fpackage.json').expect(404);
    });
  });
});
