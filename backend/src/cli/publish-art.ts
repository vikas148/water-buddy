/**
 * Uploads and publishes one art file without the admin panel, with the same checks,
 * version history and audit log:
 *   npm run art:publish -- <slot> <file> <admin-email>
 */
import { NestFactory } from '@nestjs/core';
import { readFile } from 'node:fs/promises';
import { basename } from 'node:path';
import { Pool } from 'pg';
import { AppModule } from '../app.module';
import { AdminUser } from '../common/guards/admin-auth.guard';
import { PG_POOL } from '../infra/database/database.module';
import { ArtService } from '../modules/art/art.service';

async function main() {
  const [slot, path, email] = process.argv.slice(2);
  if (!slot || !path || !email) {
    console.error('Usage: npm run art:publish -- <slot> <file> <admin-email>');
    process.exit(1);
  }
  const app = await NestFactory.createApplicationContext(AppModule, { logger: ['error'] });
  try {
    const { rows } = await app.get<Pool>(PG_POOL).query<AdminUser>(
      'SELECT id, email, role FROM admin_users WHERE lower(email) = lower($1) AND removed_at IS NULL',
      [email],
    );
    if (!rows[0]) throw new Error(`${email} is not an admin (npm run admin:add -- ${email} owner)`);
    const art = app.get(ArtService);
    const version = await art.upload(slot, { buffer: await readFile(path), originalname: basename(path) }, rows[0]);
    await art.publish(slot, version.id, rows[0]);
    console.log(`Published ${slot}: version ${version.id} (${version.sizeBytes} bytes${version.width ? `, ${version.width}x${version.height}` : ''})`);
  } finally {
    await app.close();
  }
}

main().catch((e) => {
  console.error(e instanceof Error ? e.message : e);
  process.exit(1);
});
