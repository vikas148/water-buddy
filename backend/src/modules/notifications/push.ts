import { Global, Inject, Injectable, Logger, Module } from '@nestjs/common';
import { App, getApps, initializeApp } from 'firebase-admin/app';
import { getMessaging } from 'firebase-admin/messaging';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';

export interface PushMessage {
  title: string;
  body: string;
  /** Extra fields for the app, e.g. { type: 'nudge', from: '<userId>' }. */
  data: Record<string, string>;
}

/** Talks to FCM. Abstract so tests can record pushes instead of sending them. */
export abstract class PushSender {
  /**
   * Returns the tokens FCM says are no longer valid (app uninstalled, token rotated). Throws when
   * nothing got through and FCM said why (no credentials, wrong project...), so callers don't count
   * a failure as a send.
   */
  abstract send(tokens: string[], message: PushMessage): Promise<string[]>;

  /** Whether FCM still knows [token] (a dry run, nothing shows). Null when it can't tell (e.g. no credentials). */
  async validate(_token: string): Promise<boolean | null> {
    return null;
  }
}

const DEAD_TOKEN = new Set(['messaging/registration-token-not-registered', 'messaging/invalid-registration-token']);

/** What FCM's codes mean for whoever reads the admin panel. */
const REASONS: Record<string, string> = {
  'app/invalid-credential':
    "the server has no Google credentials for sending pushes (on Cloud Run: give the API's service account the Firebase Cloud Messaging role; locally: set GOOGLE_APPLICATION_CREDENTIALS)",
  'messaging/third-party-auth-error': "Firebase rejected the server's sending credentials",
  'messaging/mismatched-credential': "the phones belong to a different Firebase project than the server's credentials",
  'messaging/quota-exceeded': "Firebase's sending quota is used up for now",
  'messaging/server-unavailable': 'Firebase Cloud Messaging is unavailable right now',
  'messaging/internal-error': 'Firebase Cloud Messaging had an internal error',
};

export function pushFailure(code: string, message: string) {
  return `${REASONS[code] ?? message.slice(0, 200)} (${code})`;
}

/**
 * Needs credentials allowed to send FCM messages: the attached service account on Cloud Run
 * (role "Firebase Cloud Messaging API Admin"), or GOOGLE_APPLICATION_CREDENTIALS locally.
 */
@Injectable()
export class FcmPushSender extends PushSender {
  private readonly log = new Logger(FcmPushSender.name);
  private readonly app: App = getApps()[0] ?? initializeApp({ projectId: process.env.FIREBASE_PROJECT_ID });

  async send(tokens: string[], message: PushMessage): Promise<string[]> {
    const dead: string[] = [];
    let delivered = 0;
    // FCM answers "OK" even when every message failed; the reasons are in each response.
    const problems = new Map<string, number>();
    for (let i = 0; i < tokens.length; i += 500) {
      const batch = tokens.slice(i, i + 500);
      const res = await getMessaging(this.app).sendEachForMulticast({
        tokens: batch,
        // Data only, so the app builds the notification itself (Olli's face, actions).
        data: { ...message.data, title: message.title, body: message.body },
        android: { priority: 'high', ttl: 60 * 60 * 1000 },
      });
      res.responses.forEach((r, j) => {
        if (r.success) {
          delivered++;
          return;
        }
        const code = r.error?.code ?? 'unknown';
        if (DEAD_TOKEN.has(code)) dead.push(batch[j]);
        else {
          const why = pushFailure(code, r.error?.message ?? '');
          problems.set(why, (problems.get(why) ?? 0) + 1);
        }
      });
    }
    if (problems.size) {
      const [first] = problems.keys();
      if (delivered === 0) throw new Error(first);
      const missed = [...problems.values()].reduce((a, b) => a + b, 0);
      this.log.warn(`${missed} of ${tokens.length} pushes not delivered: ${first}`);
    }
    return dead;
  }

  async validate(token: string): Promise<boolean | null> {
    try {
      await getMessaging(this.app).send({ token, data: { type: 'ping' } }, true);
      return true;
    } catch (e) {
      const code = (e as { code?: string }).code ?? '';
      if (DEAD_TOKEN.has(code)) return false;
      this.log.warn(`Couldn't check a push token: ${pushFailure(code, e instanceof Error ? e.message : String(e))}`);
      return null;
    }
  }
}

/** Sends to all of a user's phones, forgets dead tokens, and records the send for caps and stats. */
@Injectable()
export class PushService {
  private readonly log = new Logger(PushService.name);

  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly sender: PushSender,
  ) {}

  /** [ref] is the campaign's id for campaign sends (stats and the weekly limit). False if it couldn't be delivered. */
  async sendToUser(userId: string, source: 'nudge' | 'social' | 'campaign' | 'campaign_test', message: PushMessage, ref?: number): Promise<boolean> {
    try {
      return await this.deliver(userId, source, message, ref);
    } catch (e) {
      this.log.error(`Push to ${userId} failed: ${e instanceof Error ? e.message : e}`);
      return false;
    }
  }

  /** Like [sendToUser], but throws with FCM's reason when sending failed (for the admin panel). */
  async deliver(userId: string, source: 'nudge' | 'social' | 'campaign' | 'campaign_test', message: PushMessage, ref?: number): Promise<boolean> {
    const { rows } = await this.db.query<{ fcm_token: string }>('SELECT fcm_token FROM devices WHERE user_id = $1', [userId]);
    if (rows.length === 0) return false;
    const dead = await this.sender.send(rows.map((r) => r.fcm_token), message);
    if (dead.length) await this.db.query('DELETE FROM devices WHERE fcm_token = ANY($1::text[])', [dead]);
    if (dead.length === rows.length) return false;
    await this.db.query('INSERT INTO notification_sends (user_id, source, template_or_campaign_id) VALUES ($1, $2, $3)', [userId, source, ref ?? null]);
    return true;
  }
}

/** One notification service for nudges, social notifications and admin campaigns. */
@Global()
@Module({
  providers: [{ provide: PushSender, useClass: FcmPushSender }, PushService],
  exports: [PushService, PushSender],
})
export class NotificationsModule {}
