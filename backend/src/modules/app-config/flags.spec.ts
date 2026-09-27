import { randomUUID } from 'node:crypto';
import { DEFAULT_CONFIG, validateConfigDoc } from './config-doc';
import { bucket, Flag, isOn, validateRules } from './flags';
import { moderate } from './messages';

const flag = (over: Partial<Flag> = {}): Flag => ({ key: 'shared_pond', enabled: true, rolloutPct: 100, rules: {}, ...over });
const users = Array.from({ length: 2000 }, () => randomUUID());

describe('feature flags', () => {
  it('the kill switch wins over everything', () => {
    const f = flag({ enabled: false, rules: { userIds: [users[0]] } });
    expect(isOn(f, { userId: users[0] })).toBe(false);
  });

  it('gives each user a stable bucket', () => {
    expect(bucket('shared_pond', users[0])).toBe(bucket('shared_pond', users[0]));
    expect(bucket('shared_pond', users[0])).toBeGreaterThanOrEqual(0);
    expect(bucket('shared_pond', users[0])).toBeLessThan(100);
  });

  it('rolls out to about the right share, and raising the % only adds users', () => {
    const at10 = users.filter((u) => isOn(flag({ rolloutPct: 10 }), { userId: u }));
    const at50 = new Set(users.filter((u) => isOn(flag({ rolloutPct: 50 }), { userId: u })));
    expect(at10.length / users.length).toBeGreaterThan(0.07);
    expect(at10.length / users.length).toBeLessThan(0.13);
    expect(at10.every((u) => at50.has(u))).toBe(true);
    expect(users.filter((u) => isOn(flag({ rolloutPct: 0 }), { userId: u }))).toHaveLength(0);
  });

  it('turns testers on even at 0%', () => {
    expect(isOn(flag({ rolloutPct: 0, rules: { userIds: [users[1]] } }), { userId: users[1] })).toBe(true);
  });

  it('targets countries, app versions and a start time', () => {
    const f = flag({ rules: { countries: ['IN'], minAppVersion: 14 } });
    expect(isOn(f, { userId: users[0], country: 'in', appVersion: 14 })).toBe(true);
    expect(isOn(f, { userId: users[0], country: 'US', appVersion: 14 })).toBe(false);
    expect(isOn(f, { userId: users[0], country: null, appVersion: 14 })).toBe(false);
    expect(isOn(f, { userId: users[0], country: 'IN', appVersion: 13 })).toBe(false);
    const later = flag({ rules: { startsAt: '2030-01-01T00:00:00Z' } });
    expect(isOn(later, { userId: users[0], now: new Date('2029-12-31T23:00:00Z') })).toBe(false);
    expect(isOn(later, { userId: users[0], now: new Date('2030-01-01T01:00:00Z') })).toBe(true);
  });

  it('checks rules with readable messages', () => {
    expect(validateRules({ countries: ['in', 'us'], minAppVersion: 3, userIds: [] })).toEqual({ countries: ['IN', 'US'], minAppVersion: 3 });
    expect(() => validateRules({ countries: ['India'] })).toThrow('two-letter');
    expect(() => validateRules({ userIds: ['bob'] })).toThrow('user IDs');
    expect(() => validateRules({ premium: true })).toThrow('Unknown rule: premium');
  });
});

describe('app config', () => {
  it('accepts the defaults and rejects unknown or out-of-range values', () => {
    expect(validateConfigDoc(DEFAULT_CONFIG)).toEqual(DEFAULT_CONFIG);
    expect(() => validateConfigDoc({ ...DEFAULT_CONFIG, colour: 'blue' })).toThrow('unknown field colour');
    expect(() => validateConfigDoc({ ...DEFAULT_CONFIG, goal: { ...DEFAULT_CONFIG.goal, mlPerKg: 90 } })).toThrow('goal.mlPerKg');
    expect(() => validateConfigDoc({ ...DEFAULT_CONFIG, maintenance: { enabled: true, message: ' ' } })).toThrow('maintenance message');
  });
});

describe('message moderation', () => {
  it('keeps the no-suffering, no-shaming rules', () => {
    expect(moderate('Splish splash, time for a glass!', 'reminder')).toBeNull();
    expect(moderate('Drink or Olli will die', 'reminder')).toMatch('die');
    expect(moderate("Don't be lazy", 'reminder')).toMatch('lazy');
    expect(moderate('Did you see the fattest fish?', 'bubble')).toMatch('fat');
    expect(moderate('Diet tip: water!', 'reminder')).toBeNull(); // whole words only
    expect(moderate('This bubble line is far too long to fit on the pet', 'bubble')).toMatch('at most 40');
  });
});
