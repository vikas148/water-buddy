import { Injectable } from '@nestjs/common';

/** Invite code / deep link, accept, rate-limited nudges (Redis) queued for push. */
@Injectable()
export class FriendsService {
  async invite() {
    // TODO
    return {};
  }

  async accept() {
    // TODO
    return {};
  }

  async nudge(id: string) {
    // TODO
    return {};
  }
}
