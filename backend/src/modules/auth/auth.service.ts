import { Inject, Injectable } from '@nestjs/common';
import { Pool } from 'pg';
import { AuthUser } from '../../common/guards/firebase-auth.guard';
import { resolveTimeZone } from '../../common/timezones';
import { PG_POOL } from '../../infra/database/database.module';
import type { SessionDto } from './auth.controller';

@Injectable()
export class AuthService {
  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  async createSession(user: AuthUser, body: SessionDto) {
    const tz = body.tz && isValidTimeZone(body.tz) ? await resolveTimeZone(this.db, body.tz) : null;
    if (tz) await this.db.query('UPDATE users SET tz = $2 WHERE id = $1 AND tz IS DISTINCT FROM $2', [user.id, tz]);
    return { userId: user.id };
  }
}

export function isValidTimeZone(tz: string): boolean {
  try {
    new Intl.DateTimeFormat('en', { timeZone: tz });
    return true;
  } catch {
    return false;
  }
}
