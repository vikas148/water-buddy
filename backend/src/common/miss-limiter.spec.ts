import { Request } from 'express';
import { clientIp, MissLimiter } from './miss-limiter';

describe('MissLimiter', () => {
  it('blocks a key after too many misses in the window, then lets it go again', () => {
    const limiter = new MissLimiter(3, 60_000);
    const t = 1_000_000;
    limiter.miss('a', t);
    limiter.miss('a', t + 1000);
    expect(limiter.blockedFor('a', t + 2000)).toBe(0);
    limiter.miss('a', t + 2000);
    expect(limiter.blockedFor('a', t + 2000)).toBe(58); // until the first miss is a minute old
    expect(limiter.blockedFor('b', t + 2000)).toBe(0); // others aren't affected
    expect(limiter.blockedFor('a', t + 60_000)).toBe(0);
  });
});

describe('clientIp', () => {
  const req = (headers: Record<string, string>) => ({ headers, socket: { remoteAddress: '10.0.0.1' } }) as unknown as Request;

  it('takes the address Cloud Run added last, not ones the visitor sent', () => {
    expect(clientIp(req({ 'x-forwarded-for': '1.1.1.1, 203.0.113.7' }))).toBe('203.0.113.7');
    expect(clientIp(req({ 'x-forwarded-for': '203.0.113.7' }))).toBe('203.0.113.7');
    expect(clientIp(req({}))).toBe('10.0.0.1');
  });
});
