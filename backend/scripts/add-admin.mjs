// Adds (or updates) an admin panel user: npm run admin:add -- you@example.com owner
// Roles: owner | admin | support | content | analyst
import pg from 'pg';

const [email, role = 'owner'] = process.argv.slice(2);
const roles = ['owner', 'admin', 'support', 'content', 'analyst'];
if (!email || !email.includes('@') || !roles.includes(role)) {
  console.error(`Usage: npm run admin:add -- <email> [${roles.join('|')}]`);
  process.exit(1);
}
const client = new pg.Client({ connectionString: process.env.DATABASE_URL });
await client.connect();
await client.query(
  `INSERT INTO admin_users (email, role) VALUES (lower($1), $2)
   ON CONFLICT (email) DO UPDATE SET role = EXCLUDED.role, removed_at = NULL`,
  [email, role],
);
console.log(`${email.toLowerCase()} is now ${role}`);
await client.end();
