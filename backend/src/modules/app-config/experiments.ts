import { createHash } from 'node:crypto';

export interface Variant {
  key: string;
  weight: number;
}

/** A stable variant per user and experiment, in proportion to the weights. */
export function pickVariant(experimentKey: string, userId: string, variants: Variant[]): string {
  const total = variants.reduce((sum, v) => sum + Math.max(0, v.weight), 0);
  if (total <= 0) return variants[0]?.key ?? 'control';
  let n = createHash('sha256').update(`exp:${experimentKey}:${userId}`).digest().readUInt32BE(0) % total;
  for (const v of variants) {
    n -= Math.max(0, v.weight);
    if (n < 0) return v.key;
  }
  return variants[variants.length - 1].key;
}

/** Returns cleaned variants, or throws a readable message for the admin panel. */
export function validateVariants(input: unknown): Variant[] {
  if (!Array.isArray(input) || input.length < 2 || input.length > 6) throw new Error('Give 2 to 6 variants');
  const seen = new Set<string>();
  return input.map((v) => {
    const key = typeof v?.key === 'string' ? v.key.trim() : '';
    if (!/^[a-z0-9][a-z0-9_-]{0,30}$/.test(key)) throw new Error('Variant keys: lowercase letters, numbers, - and _');
    if (seen.has(key)) throw new Error(`Variant ${key} is listed twice`);
    seen.add(key);
    if (!Number.isInteger(v?.weight) || v.weight < 0 || v.weight > 100) throw new Error('Weights are whole numbers from 0 to 100');
    return { key, weight: v.weight };
  });
}
