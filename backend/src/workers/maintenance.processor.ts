import { Injectable } from '@nestjs/common';

/** Weekly friend leaderboard snapshot, stale device cleanup, nightly subscription reconciliation. */
@Injectable()
export class MaintenanceProcessor {
  async process(job: { name: string; data: unknown }) {
    // TODO
  }
}
