// Minimal forward-only migration runner: applies db/migrations/*.sql in order, once each.
import { readdir, readFile } from 'node:fs/promises';
import pg from 'pg';

const client = new pg.Client({ connectionString: process.env.DATABASE_URL });
await client.connect();
await client.query('CREATE TABLE IF NOT EXISTS schema_migrations (name text PRIMARY KEY, applied_at timestamptz DEFAULT now())');
const done = new Set((await client.query('SELECT name FROM schema_migrations')).rows.map((r) => r.name));
const files = (await readdir(new URL('../db/migrations/', import.meta.url))).filter((f) => f.endsWith('.sql')).sort();
for (const f of files) {
  if (done.has(f)) continue;
  const sql = await readFile(new URL(`../db/migrations/${f}`, import.meta.url), 'utf8');
  await client.query('BEGIN');
  await client.query(sql);
  await client.query('INSERT INTO schema_migrations(name) VALUES ($1)', [f]);
  await client.query('COMMIT');
  console.log(`applied ${f}`);
}
await client.end();
