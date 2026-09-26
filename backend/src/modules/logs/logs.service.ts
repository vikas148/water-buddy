import { Injectable } from '@nestjs/common';

/** Upsert drink logs by client UUID (idempotent batch). */
@Injectable()
export class LogsService {
  async batchUpsert() {
    // TODO
    return {};
  }
}
