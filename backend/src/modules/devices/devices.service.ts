import { GoneException, Inject, Injectable } from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';
import { PushSender } from '../notifications/push';

/**
 * FCM tokens per phone. A token moves to whoever registers it last (a shared or reset phone).
 * A token FCM no longer knows (Google Play services reset its registrations) is refused with 410,
 * and the app then asks Firebase for a new one.
 */
@Injectable()
export class DevicesService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly push: PushSender,
  ) {}

  async register(userId: string, token: string, appVersion?: string, osVersion?: string) {
    if ((await this.push.validate(token)) === false) {
      await this.db.query('DELETE FROM devices WHERE fcm_token = $1', [token]);
      throw new GoneException('This push token is no longer valid; get a new one from Firebase');
    }
    await this.db.query(
      `INSERT INTO devices (user_id, fcm_token, app_version, os_version, last_seen_at) VALUES ($1, $2, $3, $4, now())
       ON CONFLICT (fcm_token) DO UPDATE
         SET user_id = EXCLUDED.user_id, app_version = EXCLUDED.app_version, os_version = EXCLUDED.os_version, last_seen_at = now()`,
      [userId, token, appVersion ?? null, osVersion ?? null],
    );
    return { registered: true };
  }
}
