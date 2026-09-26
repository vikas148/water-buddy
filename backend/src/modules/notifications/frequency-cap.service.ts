import { Injectable } from '@nestjs/common';

export const NUDGE_LIMITS = { perSenderPerFriendPerDay: 3, receivedPerDay: 10 };

@Injectable()
export class FrequencyCapService {
  /** Redis counters; also enforce quiet hours and the weekly campaign cap. */
  async allow(key: string, limit: number, windowSeconds: number): Promise<boolean> {
    // TODO: INCR + EXPIRE in Redis
    return true;
  }
}
