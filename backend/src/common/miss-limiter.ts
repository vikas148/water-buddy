import { Request } from 'express';

/** Keys remembered at most; the oldest are forgotten first, so a flood can't fill the memory. */
const MAX_KEYS = 20_000;

/**
 * Counts wrong guesses (friend codes) per key in a sliding window, so nobody can try code after
 * code until one belongs to a real person. Kept in memory: each server instance counts on its own.
 */
export class MissLimiter {
  private readonly misses = new Map<string, number[]>();

  constructor(
    private readonly max: number,
    private readonly windowMs: number,
  ) {}

  /** Seconds until [key] may guess again, or 0 when it may now. */
  blockedFor(key: string, now = Date.now()): number {
    const recent = this.recent(key, now);
    return recent.length >= this.max ? Math.max(1, Math.ceil((recent[0] + this.windowMs - now) / 1000)) : 0;
  }

  miss(key: string, now = Date.now()) {
    const recent = this.recent(key, now);
    recent.push(now);
    this.misses.delete(key);
    this.misses.set(key, recent);
    if (this.misses.size > MAX_KEYS) this.misses.delete(this.misses.keys().next().value!);
  }

  private recent(key: string, now: number) {
    return (this.misses.get(key) ?? []).filter((t) => now - t < this.windowMs);
  }
}

/**
 * The visitor's address as Google's front end saw it: Cloud Run adds it as the last
 * X-Forwarded-For entry. Earlier entries come from the visitor and can be made up.
 */
export function clientIp(req: Request): string {
  const forwarded = req.headers['x-forwarded-for']?.toString().split(',').pop()?.trim();
  return forwarded || req.socket?.remoteAddress || 'unknown';
}
