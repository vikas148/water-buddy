import { Injectable } from '@nestjs/common';

/** Nightly per-timezone day close: daily_totals, streaks, evolution stages. Spread across the first hour. */
@Injectable()
export class StreaksProcessor {
  async process(job: { name: string; data: unknown }) {
    // TODO
  }
}
