import { Injectable } from '@nestjs/common';

/** Sends nudges, social notifications and campaign batches (500 tokens each), spread over 10-30 min. */
@Injectable()
export class PushProcessor {
  async process(job: { name: string; data: unknown }) {
    // TODO
  }
}
