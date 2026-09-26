import { Injectable } from '@nestjs/common';

/** Handles Play RTDN events from Pub/Sub: renewals, cancels, grace, hold, pause, revoke, refund. Stores billing_events. */
@Injectable()
export class BillingProcessor {
  async process(job: { name: string; data: unknown }) {
    // TODO
  }
}
