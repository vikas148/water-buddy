import { Global, Inject, Injectable, Module } from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';

export interface AuditEntry {
  adminId: string;
  action: string;
  target?: string;
  reason?: string;
  before?: unknown;
  after?: unknown;
}

/** Every admin change is recorded (guide: "every action written to an audit log"). */
@Injectable()
export class AuditService {
  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  async record(e: AuditEntry) {
    await this.db.query(
      'INSERT INTO audit_log (admin_id, action, target, reason, before, after) VALUES ($1, $2, $3, $4, $5, $6)',
      [e.adminId, e.action, e.target ?? null, e.reason ?? null, e.before === undefined ? null : JSON.stringify(e.before), e.after === undefined ? null : JSON.stringify(e.after)],
    );
  }
}

@Global()
@Module({ providers: [AuditService], exports: [AuditService] })
export class AuditModule {}
