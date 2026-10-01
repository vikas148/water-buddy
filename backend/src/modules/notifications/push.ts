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
  /** Returns the tokens FCM says are no longer valid (app uninstalled, token rotated). */
  abstract send(tokens: string[], message: PushMessage): Promise<string[]>;
}

/**
 * Needs credentials allowed to send FCM messages: the attached service account on Cloud Run
 * (role "Firebase Cloud Messaging API Admin"), or GOOGLE_APPLICATION_CREDENTIALS locally.
 */
@Injectable()
export class FcmPushSender extends PushSender {
  private readonly app: App = getApps()[0] ?? initializeApp({ projectId: process.env.FIREBASE_PROJECT_ID });

  async send(tokens: string[], message: PushMessage): Promise<string[]> {
    const dead: string[] = [];
    for (let i = 0; i < tokens.length; i += 500) {
      const batch = tokens.slice(i, i + 500);
      const res = await getMessaging(this.app).sendEachForMulticast({
        tokens: batch,
        // Data only, so the app builds the notification itself (Olli's face, actions).
        data: { ...message.data, title: message.title, body: message.body },
        android: { priority: 'high', ttl: 60 * 60 * 1000 },
      });
      res.responses.forEach((r, j) => {
        const code = r.error?.code;
        if (code === 'messaging/registration-token-not-registered' || code === 'messaging/invalid-registration-token') dead.push(batch[j]);
      });
    }
    return dead;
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

  /** [ref] is the campaign's id for campaign sends (stats and the weekly limit). */
  async sendToUser(userId: string, source: 'nudge' | 'social' | 'campaign' | 'campaign_test', message: PushMessage, ref?: number): Promise<boolean> {
    const { rows } = await this.db.query<{ fcm_token: string }>('SELECT fcm_token FROM devices WHERE user_id = $1', [userId]);
    if (rows.length === 0) return false;
    try {
      const dead = await this.sender.send(rows.map((r) => r.fcm_token), message);
      if (dead.length) await this.db.query('DELETE FROM devices WHERE fcm_token = ANY($1::text[])', [dead]);
      await this.db.query('INSERT INTO notification_sends (user_id, source, template_or_campaign_id) VALUES ($1, $2, $3)', [userId, source, ref ?? null]);
      return dead.length < rows.length;
    } catch (e) {
      this.log.error(`Push to ${userId} failed: ${e}`);
      return false;
    }
  }
}

/** One notification service for nudges, social notifications and admin campaigns. */
@Global()
@Module({
  providers: [{ provide: PushSender, useClass: FcmPushSender }, PushService],
  exports: [PushService, PushSender],
})
export class NotificationsModule {}
