import { Injectable } from '@nestjs/common';

@Injectable()
export class AuditService {
  async record(entry: { adminId: string; action: string; target?: string; reason?: string; before?: unknown; after?: unknown }) {
    // TODO: INSERT INTO audit_log
  }
}
