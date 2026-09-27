import { Controller, Get, Inject, Module, ServiceUnavailableException } from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';

/** For Cloud Run and uptime checks: up, and able to reach the database. */
@Controller('healthz')
export class HealthController {
  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  @Get()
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
