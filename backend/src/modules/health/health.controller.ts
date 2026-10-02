import { Controller, Get, Inject, Module, ServiceUnavailableException } from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';

/**
 * For uptime checks: up, and able to reach the database. /health is the one to use on Cloud Run,
 * which keeps paths ending in "z" (like /healthz) for itself; /healthz still works locally.
 */
@Controller()
export class HealthController {
  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  @Get(['health', 'healthz'])
  async check() {
    try {
      await this.db.query('SELECT 1');
    } catch {
      throw new ServiceUnavailableException('Database unreachable');
    }
    return { ok: true };
  }
}

@Module({ controllers: [HealthController] })
export class HealthModule {}
