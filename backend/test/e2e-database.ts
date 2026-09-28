/**
 * The e2e tests empty tables before each test, so they must never run against a real database.
 * Without DATABASE_URL they use the local test database (see "Tests" in the README); any
 * database whose name doesn't end in "_test" is refused. Runs before .env is read, and .env
 * never overrides a variable that is already set.
 */
const url = process.env.DATABASE_URL ?? 'postgres://waterbuddy:waterbuddy@localhost:5432/waterbuddy_test';
const dbName = new URL(url).pathname.replace(/^\//, '');
if (!dbName.endsWith('_test')) {
  throw new Error(`Refusing to run e2e tests against database "${dbName}": they delete data. Use a database whose name ends in _test.`);
}
process.env.DATABASE_URL = url;

export {};
