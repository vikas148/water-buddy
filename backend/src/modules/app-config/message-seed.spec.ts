import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { KINDS, MessageKind, moderate, MOODS } from './messages';

/** Every line the migrations add must pass the same checks as lines written in the admin panel. */
describe('seeded message packs', () => {
  const sql = readFileSync(join(__dirname, '../../../db/migrations/0011_messages_and_campaigns.sql'), 'utf8');
  // ('MOOD', 'kind', 'text') in the first list, ('MOOD', 'locale', 'kind', 'text') in the second.
  const rows = [...sql.matchAll(/^\s*\('([A-Z_]+)', (?:'([a-z]{2})', )?'([a-z_]+)', '((?:[^']|'')*)'\),?$/gm)].map((m) => ({
    mood: m[1],
    locale: m[2] ?? 'en',
    kind: m[3] as MessageKind,
    text: m[4].replace(/''/g, "'"),
  }));

  it('finds the lines', () => {
    // Every row of the two VALUES lists was read.
    expect(rows.length).toBe((sql.match(/^ {2}\('/gm) ?? []).length);
    expect(rows.length).toBeGreaterThan(140);
  });

  it('passes the copy rules (length, no shaming, the buddy never suffers)', () => {
    const problems = rows.map((r) => ({ ...r, problem: moderate(r.text, r.kind) })).filter((r) => r.problem);
    expect(problems).toEqual([]);
  });

  it('uses known moods and kinds, ANY only for after-snooze lines', () => {
    for (const r of rows) {
      expect(KINDS).toContain(r.kind);
      if (r.kind === 'sassy' || r.kind === 'sassy_bubble') expect(r.mood).toBe('ANY');
      else expect(MOODS).toContain(r.mood);
    }
  });

  it('has English and Hindi lines for every mood and kind', () => {
    for (const locale of ['en', 'hi']) {
      for (const kind of ['reminder', 'bubble'] as const) {
        for (const mood of MOODS) expect(rows.some((r) => r.locale === locale && r.kind === kind && r.mood === mood)).toBe(true);
      }
      expect(rows.filter((r) => r.locale === locale && r.kind === 'sassy').length).toBeGreaterThanOrEqual(4);
      expect(rows.filter((r) => r.locale === locale && r.kind === 'sassy_bubble').length).toBeGreaterThanOrEqual(3);
    }
  });

  it('has no line twice', () => {
    const keys = rows.map((r) => `${r.locale}|${r.kind}|${r.mood}|${r.text}`);
    expect(new Set(keys).size).toBe(keys.length);
  });
});
