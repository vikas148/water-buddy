import { Inject, Injectable } from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';

/** FCM tokens per phone. A token moves to whoever registers it last (a shared or reset phone). */
@Injectable()
export class DevicesService {
  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  async register(userId: string, token: string, appVersion?: string, osVersion?: string) {
    await this.db.query(
      `INSERT INTO devices (user_id, fcm_token, app_version, os_version, last_seen_at) VALUES ($1, $2, $3, $4, now())
       ON CONFLICT (fcm_token) DO UPDATE
         SET user_id = EXCLUDED.user_id, app_version = EXCLUDED.app_version, os_version = EXCLUDED.os_version, last_seen_at = now()`,
      [userId, token, appVersion ?? null, osVersion ?? null],
    );
    return { registered: true };
  }
}
