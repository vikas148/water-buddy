/**
 * App settings changed without a release. Mirrors what the Android app reads
 * (core/data config); unknown fields are rejected so typos don't silently do nothing.
 */
export interface AppConfigDoc {
  /** Builds with a lower version code must update before they can be used. */
  minSupportedVersion: number;
  maintenance: { enabled: boolean; message: string };
  goal: {
    mlPerKg: number;
    defaultMl: number;
    activityMl: Record<'LOW' | 'MODERATE' | 'HIGH', number>;
    climateMl: Record<'COOL' | 'TEMPERATE' | 'HOT' | 'VERY_HOT', number>;
    /** Sweat replaced per minute of exercise (a week's minutes are spread over the days). */
    exerciseMlPerMin: number;
    pregnancyMl: number;
    breastfeedingMl: number;
    /** The goal never goes below or above these. */
    minMl: number;
    maxMl: number;
  };
  reminders: { snoozeMinutes: number };
}

/** Goal fields added later; a config published before them gets these values. */
export const GOAL_EXTRAS = { exerciseMlPerMin: 10, pregnancyMl: 300, breastfeedingMl: 700, minMl: 1200, maxMl: 5000 };

/** Used until an admin publishes a config; the same values the app has built in. */
export const DEFAULT_CONFIG: AppConfigDoc = {
  minSupportedVersion: 1,
  maintenance: { enabled: false, message: '' },
  goal: {
    mlPerKg: 35,
    defaultMl: 2000,
    activityMl: { LOW: 0, MODERATE: 350, HIGH: 700 },
    climateMl: { COOL: 0, TEMPERATE: 0, HOT: 500, VERY_HOT: 750 },
    ...GOAL_EXTRAS,
  },
  reminders: { snoozeMinutes: 10 },
};

function obj(v: unknown, path: string): Record<string, unknown> {
  if (typeof v !== 'object' || v === null || Array.isArray(v)) throw new Error(`${path} must be an object`);
  return v as Record<string, unknown>;
}

function onlyKeys(o: Record<string, unknown>, keys: string[], path: string) {
  const extra = Object.keys(o).filter((k) => !keys.includes(k));
  if (extra.length) throw new Error(`${path}: unknown field ${extra.join(', ')}`);
}

function int(v: unknown, path: string, min: number, max: number): number {
  if (!Number.isInteger(v) || (v as number) < min || (v as number) > max) throw new Error(`${path} must be a whole number from ${min} to ${max}`);
  return v as number;
}

function intMap<K extends string>(v: unknown, keys: K[], path: string, min: number, max: number): Record<K, number> {
  const o = obj(v, path);
  onlyKeys(o, keys, path);
  return Object.fromEntries(keys.map((k) => [k, int(o[k], `${path}.${k}`, min, max)])) as Record<K, number>;
}

/** Returns a clean copy, or throws a readable message for the admin panel. */
export function validateConfigDoc(input: unknown): AppConfigDoc {
  const d = obj(input, 'config');
  onlyKeys(d, ['minSupportedVersion', 'maintenance', 'goal', 'reminders'], 'config');
  const m = obj(d.maintenance, 'maintenance');
  onlyKeys(m, ['enabled', 'message'], 'maintenance');
  if (typeof m.enabled !== 'boolean') throw new Error('maintenance.enabled must be true or false');
  if (typeof m.message !== 'string' || m.message.length > 200) throw new Error('maintenance.message must be text up to 200 characters');
  if (m.enabled && !m.message.trim()) throw new Error('Write a maintenance message to show while maintenance is on');
  const g = obj(d.goal, 'goal');
  onlyKeys(g, ['mlPerKg', 'defaultMl', 'activityMl', 'climateMl', ...Object.keys(GOAL_EXTRAS)], 'goal');
  const extra = (key: keyof typeof GOAL_EXTRAS, min: number, max: number) => (g[key] === undefined ? GOAL_EXTRAS[key] : int(g[key], `goal.${key}`, min, max));
  const minMl = extra('minMl', 800, 3000);
  const maxMl = extra('maxMl', 3000, 8000);
  if (minMl >= maxMl) throw new Error('goal.minMl must be below goal.maxMl');
  const r = obj(d.reminders, 'reminders');
  onlyKeys(r, ['snoozeMinutes'], 'reminders');
  return {
    minSupportedVersion: int(d.minSupportedVersion, 'minSupportedVersion', 1, 1_000_000),
    maintenance: { enabled: m.enabled, message: m.message.trim() },
    goal: {
      mlPerKg: int(g.mlPerKg, 'goal.mlPerKg', 20, 50),
      defaultMl: int(g.defaultMl, 'goal.defaultMl', 1000, 5000),
      activityMl: intMap(g.activityMl, ['LOW', 'MODERATE', 'HIGH'], 'goal.activityMl', 0, 1500),
      climateMl: intMap(g.climateMl, ['COOL', 'TEMPERATE', 'HOT', 'VERY_HOT'], 'goal.climateMl', 0, 1500),
      exerciseMlPerMin: extra('exerciseMlPerMin', 0, 30),
      pregnancyMl: extra('pregnancyMl', 0, 1000),
      breastfeedingMl: extra('breastfeedingMl', 0, 1500),
      minMl,
      maxMl,
    },
    reminders: { snoozeMinutes: int(r.snoozeMinutes, 'reminders.snoozeMinutes', 5, 60) },
  };
}
