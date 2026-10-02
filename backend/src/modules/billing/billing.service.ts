import { BadGatewayException, BadRequestException, Inject, Injectable, Logger } from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';
import { ProgressService } from '../logs/progress.service';
import { PlayApi, PlayProductPurchase, PlaySubscription } from './play-api';

/** States in which a subscription gives Premium (canceled ones run until they expire). */
export const ENTITLED_STATES = ['active', 'canceled', 'grace'];

/** Subscription products the app sells (Play Console product ids). */
const PRODUCTS = (process.env.PREMIUM_PRODUCT_IDS ?? 'premium').split(',').map((s) => s.trim());

/** Droplet packs (one-time Play products): product id to Droplets, from DROPLET_PACKS="id:amount,...". */
export const DROPLET_PACKS: Record<string, number> = Object.fromEntries(
  (process.env.DROPLET_PACKS ?? 'droplets_500:500,droplets_1200:1200,droplets_3000:3000')
    .split(',')
    .map((s) => s.split(':').map((x) => x.trim()))
    .filter(([id, n]) => id && Number(n) > 0)
    .map(([id, n]) => [id, Number(n)]),
);

/** Months one charge of a base plan pays for: yearly plans 12, everything else 1. */
export function periodMonths(basePlan: string | null | undefined): number {
  return /year|annual/i.test(basePlan ?? '') ? 12 : 1;
}

export interface Entitlement {
  premium: boolean;
  /** When Premium ends if nothing renews it; null when it doesn't end (or there's none). */
  until: string | null;
  source: 'play' | 'promo' | null;
  plan: string | null;
  state: string | null;
  inTrial: boolean;
  autoRenew: boolean;
  /** Promo Premium that was a gift the app can mention: 'waitlist' (the free month for joining before launch). */
  gift: string | null;
}

/** Play's real-time developer notification types (subscriptionNotification.notificationType). */
const RTDN_TYPES: Record<number, string> = {
  1: 'recovered',
  2: 'renewed',
  3: 'canceled',
  4: 'purchased',
  5: 'on_hold',
  6: 'in_grace_period',
  7: 'restarted',
  8: 'price_change_confirmed',
  9: 'deferred',
  10: 'paused',
  11: 'pause_schedule_changed',
  12: 'revoked',
  13: 'expired',
  17: 'items_changed',
  18: 'cancellation_scheduled',
  19: 'price_change_updated',
  20: 'pending_purchase_canceled',
};

/**
 * Premium through Google Play: the phone buys, the server checks the purchase with Play,
 * stores it, grants Premium and acknowledges it (Play refunds unacknowledged purchases after
 * three days). Play's notifications and a nightly check keep the state right afterwards.
 */
@Injectable()
export class BillingService {
  private readonly log = new Logger(BillingService.name);

  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly play: PlayApi,
    private readonly progress: ProgressService,
  ) {}

  async entitlement(userId: string): Promise<Entitlement> {
    const [subs, promo] = await Promise.all([
      this.db.query(
        `SELECT product_id, base_plan, state, expires_at, in_trial, auto_renew FROM subscriptions
         WHERE user_id = $1 AND state = ANY($2) AND (expires_at IS NULL OR expires_at > now())
         ORDER BY expires_at DESC NULLS FIRST LIMIT 1`,
        [userId, ENTITLED_STATES],
      ),
      this.db.query(
        `SELECT expires_at AS until, source FROM promo_entitlements
         WHERE user_id = $1 AND revoked_at IS NULL AND expires_at > now() ORDER BY expires_at DESC LIMIT 1`,
        [userId],
      ),
    ]);
    const s = subs.rows[0];
    if (s) {
      return {
        premium: true,
        until: s.expires_at?.toISOString?.() ?? s.expires_at ?? null,
        source: 'play',
        plan: s.base_plan ?? s.product_id,
        state: s.state,
        inTrial: s.in_trial,
        autoRenew: s.auto_renew ?? false,
        gift: null,
      };
    }
    const p = promo.rows[0];
    if (p) {
      const gift = p.source === 'admin' ? null : p.source;
      return { premium: true, until: new Date(p.until).toISOString(), source: 'promo', plan: null, state: null, inTrial: false, autoRenew: false, gift };
    }
    return { premium: false, until: null, source: null, plan: null, state: null, inTrial: false, autoRenew: false, gift: null };
  }

  private async fetch(token: string): Promise<PlaySubscription> {
    try {
      return await this.play.getSubscription(token);
    } catch (e) {
      this.log.error(`Play lookup failed: ${e}`);
      throw new BadGatewayException("Couldn't check the purchase with Google Play. Please try again.");
    }
  }

  private async event(userId: string | null, token: string | null, type: string, payload: unknown) {
    await this.db.query('INSERT INTO billing_events (user_id, purchase_token, event_type, payload) VALUES ($1, $2, $3, $4)', [
      userId,
      token,
      type,
      JSON.stringify(payload ?? {}),
    ]);
  }

  /** Saves Play's view of a purchase token; the token moves to [userId] if another account had it. */
  private async store(userId: string, token: string, sub: PlaySubscription, price?: { micros?: number; currency?: string }) {
    const before = await this.db.query('SELECT user_id FROM subscriptions WHERE purchase_token = $1', [token]);
    await this.db.query(
      `INSERT INTO subscriptions (user_id, product_id, purchase_token, state, expires_at, auto_renew, base_plan, offer, in_trial,
                                  acknowledged, latest_order_id, started_at, price_micros, currency, updated_at)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14, now())
       ON CONFLICT (purchase_token) DO UPDATE SET
         user_id = EXCLUDED.user_id, product_id = EXCLUDED.product_id, state = EXCLUDED.state, expires_at = EXCLUDED.expires_at,
         auto_renew = EXCLUDED.auto_renew, base_plan = EXCLUDED.base_plan, offer = EXCLUDED.offer, in_trial = EXCLUDED.in_trial,
         acknowledged = subscriptions.acknowledged OR EXCLUDED.acknowledged, latest_order_id = EXCLUDED.latest_order_id,
         started_at = COALESCE(subscriptions.started_at, EXCLUDED.started_at),
         price_micros = COALESCE(EXCLUDED.price_micros, subscriptions.price_micros),
         currency = COALESCE(EXCLUDED.currency, subscriptions.currency), updated_at = now()`,
      [
        userId,
        sub.productId,
        token,
        sub.state,
        sub.expiresAt,
        sub.autoRenew,
        sub.basePlanId,
        sub.offerId,
        sub.inTrial,
        sub.acknowledged,
        sub.latestOrderId,
        sub.startedAt,
        price?.micros ?? null,
        price?.currency ?? null,
      ],
    );
    // An upgrade or resubscribe replaces the earlier purchase.
    if (sub.linkedPurchaseToken) {
      await this.db.query("UPDATE subscriptions SET state = 'replaced', updated_at = now() WHERE purchase_token = $1", [sub.linkedPurchaseToken]);
    }
    await this.recordCharge(token, sub);
    return before.rows[0]?.user_id as string | undefined;
  }

  /**
   * Adds the subscription's latest paid order to the payments ledger (revenue, MRR). Play gives each
   * renewal a new order ID, so every charge shows up once, whichever of verify, a notification or the
   * nightly check sees it first. Free trial orders cost nothing and are left out.
   */
  private async recordCharge(token: string, sub: PlaySubscription) {
    if (!sub.latestOrderId || sub.inTrial || !ENTITLED_STATES.includes(sub.state)) return;
    const months = periodMonths(sub.basePlanId);
    await this.db.query(
      `INSERT INTO payments (order_id, user_id, purchase_token, kind, product_id, plan, period_months, amount_micros, currency, country, charged_at)
       SELECT $1, s.user_id, s.purchase_token, 'subscription', s.product_id, s.base_plan, $2, s.price_micros, s.currency, u.country,
              -- The period it pays for ends when the subscription does (seen late, it still lands in the right month).
              LEAST(now(), COALESCE(s.expires_at - make_interval(months => $2), now()))
       FROM subscriptions s LEFT JOIN users u ON u.id = s.user_id WHERE s.purchase_token = $3
       ON CONFLICT (order_id) DO NOTHING`,
      [sub.latestOrderId, months, token],
    );
  }

  /** POST /v1/billing/verify: called by the app right after a purchase and on "Restore". */
  async verify(userId: string, productId: string, token: string, price?: { micros?: number; currency?: string }): Promise<Entitlement> {
    const sub = await this.fetch(token);
    if (!PRODUCTS.includes(sub.productId) || (productId && productId !== sub.productId)) {
      throw new BadRequestException('That purchase is not a Water Buddy Premium subscription');
    }
    const previousOwner = await this.store(userId, token, sub, price);
    await this.event(userId, token, previousOwner && previousOwner !== userId ? 'transferred' : 'verified', {
      state: sub.state,
      productId: sub.productId,
      basePlan: sub.basePlanId,
      inTrial: sub.inTrial,
      expiresAt: sub.expiresAt,
    });
    if (!sub.acknowledged && ENTITLED_STATES.includes(sub.state)) {
      try {
        await this.play.acknowledge(sub.productId, token);
        await this.db.query('UPDATE subscriptions SET acknowledged = true WHERE purchase_token = $1', [token]);
      } catch (e) {
        // Premium is granted anyway; the nightly check retries within Play's three days.
        this.log.error(`Acknowledge failed for ${sub.latestOrderId}: ${e}`);
      }
    }
    return this.entitlement(userId);
  }

  /**
   * POST /v1/billing/verify-product: a Droplet pack was bought. Checks it with Play, adds the
   * Droplets once per purchase (verifying again is safe), then consumes it so it can be bought again.
   */
  async verifyProduct(userId: string, productId: string, token: string, price?: { micros?: number; currency?: string }) {
    const perPack = DROPLET_PACKS[productId];
    if (!perPack) throw new BadRequestException('That is not a Water Buddy product');
    let p: PlayProductPurchase;
    try {
      p = await this.play.getProductPurchase(productId, token);
    } catch (e) {
      this.log.error(`Play product lookup failed: ${e}`);
      throw new BadGatewayException("Couldn't check the purchase with Google Play. Please try again.");
    }
    if (p.state === 'pending') return { granted: 0, pending: true, droplets: await this.progress.balance(userId) };
    if (p.state !== 'purchased') throw new BadRequestException('That purchase was cancelled');

    const amount = perPack * Math.max(1, p.quantity);
    const client = await this.db.connect();
    let granted = 0;
    try {
      await client.query('BEGIN');
      await client.query('SELECT pg_advisory_xact_lock(hashtext($1))', [`wallet:${userId}`]);
      const ins = await client.query(
        `INSERT INTO product_purchases (purchase_token, user_id, product_id, order_id, droplets, price_micros, currency, consumed)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8) ON CONFLICT (purchase_token) DO NOTHING RETURNING purchase_token`,
        [token, userId, productId, p.orderId, amount, price?.micros ?? null, price?.currency ?? null, p.consumed],
      );
      if (ins.rows[0]) {
        await client.query('INSERT INTO wallet_txns (user_id, delta, reason, ref) VALUES ($1, $2, $3, $4)', [userId, amount, 'purchase', p.orderId ?? productId]);
        await client.query(
          `INSERT INTO payments (order_id, user_id, purchase_token, kind, product_id, amount_micros, currency, country, charged_at)
           SELECT $1, $2, $3, 'pack', $4, $5, $6, (SELECT country FROM users WHERE id = $2), now()
           ON CONFLICT (order_id) DO NOTHING`,
          [p.orderId ?? token, userId, token, productId, price?.micros ?? null, price?.currency ?? null],
        );
        granted = amount;
      }
      await client.query('COMMIT');
    } catch (e) {
      await client.query('ROLLBACK');
      throw e;
    } finally {
      client.release();
    }
    await this.event(userId, token, granted ? 'droplets_purchased' : 'droplets_verified_again', { productId, orderId: p.orderId, droplets: amount });
    if (!p.consumed) {
      try {
        await this.play.consumeProduct(productId, token);
        await this.db.query('UPDATE product_purchases SET consumed = true WHERE purchase_token = $1', [token]);
      } catch (e) {
        // The Droplets are in; the app consumes it too, and the next verify retries.
        this.log.warn(`Consume failed for ${p.orderId}: ${e}`);
      }
    }
    return { granted, pending: false, droplets: await this.progress.balance(userId) };
  }

  /**
   * Play's real-time developer notifications (Pub/Sub push). Looks the purchase up again rather
   * than trusting the message, and keeps every event for the payment timeline.
   */
  async handleNotification(body: { message?: { data?: string } }) {
    const raw = body?.message?.data;
    if (!raw) throw new BadRequestException('No message');
    let msg: {
      testNotification?: object;
      subscriptionNotification?: { notificationType: number; purchaseToken: string; subscriptionId: string };
      voidedPurchaseNotification?: { purchaseToken: string; orderId: string; refundType?: number };
      oneTimeProductNotification?: { notificationType: number; purchaseToken: string; sku: string };
    };
    try {
      msg = JSON.parse(Buffer.from(raw, 'base64').toString('utf8'));
    } catch {
      throw new BadRequestException('Unreadable message');
    }
    if (msg.testNotification) {
      await this.event(null, null, 'test', msg.testNotification);
      return { ok: true };
    }
    if (msg.voidedPurchaseNotification) {
      const { purchaseToken, orderId } = msg.voidedPurchaseNotification;
      // The refunded order leaves revenue (a subscription refund names the order; a pack has just one).
      await this.db.query(
        `UPDATE payments SET refunded_at = now()
         WHERE refunded_at IS NULL AND (order_id = $1 OR (kind = 'pack' AND purchase_token = $2))`,
        [orderId ?? '', purchaseToken],
      );
      // A refunded Droplet pack takes its Droplets back (the balance may dip below zero).
      const pack = await this.db.query(
        'UPDATE product_purchases SET refunded_at = now() WHERE purchase_token = $1 AND refunded_at IS NULL RETURNING user_id, droplets, order_id',
        [purchaseToken],
      );
      if (pack.rows[0]) {
        const { user_id, droplets, order_id } = pack.rows[0];
        await this.db.query('INSERT INTO wallet_txns (user_id, delta, reason, ref) VALUES ($1, $2, $3, $4)', [user_id, -droplets, 'refund', order_id ?? purchaseToken.slice(0, 40)]);
        await this.event(user_id, purchaseToken, 'droplets_refunded', msg.voidedPurchaseNotification);
        return { ok: true };
      }
      const { rows } = await this.db.query(
        "UPDATE subscriptions SET state = 'revoked', updated_at = now() WHERE purchase_token = $1 RETURNING user_id",
        [purchaseToken],
      );
      await this.event(rows[0]?.user_id ?? null, purchaseToken, 'refunded', msg.voidedPurchaseNotification);
      return { ok: true };
    }
    if (msg.oneTimeProductNotification) {
      // A Droplet pack was bought (1) or a pending payment was cancelled (2). The app adds the Droplets when it
      // reports the purchase (also on its next start), so this is only kept for support.
      const p = msg.oneTimeProductNotification;
      const { rows } = await this.db.query('SELECT user_id FROM product_purchases WHERE purchase_token = $1', [p.purchaseToken]);
      await this.event(rows[0]?.user_id ?? null, p.purchaseToken, p.notificationType === 2 ? 'pack_canceled' : 'pack_purchased', p);
      return { ok: true };
    }
    const n = msg.subscriptionNotification;
    if (!n) return { ok: true };
    const type = RTDN_TYPES[n.notificationType] ?? `type_${n.notificationType}`;
    const { rows } = await this.db.query('SELECT user_id FROM subscriptions WHERE purchase_token = $1', [n.purchaseToken]);
    const userId: string | null = rows[0]?.user_id ?? null;
    if (userId) {
      // Throws (so Pub/Sub retries) if Play can't be reached.
      const sub = await this.play.getSubscription(n.purchaseToken);
      await this.store(userId, n.purchaseToken, sub);
    }
    // Before the app has called verify the owner is unknown; the event is kept and verify links it.
    await this.event(userId, n.purchaseToken, type, n);
    return { ok: true };
  }

  /**
   * Nightly: re-checks subscriptions that should have renewed or expired by now, and purchases
   * still waiting to be acknowledged. Run from Cloud Scheduler.
   */
  async reconcile(limit = 500) {
    const { rows } = await this.db.query(
      `SELECT user_id, purchase_token, state FROM subscriptions
       WHERE (state = ANY($1) AND expires_at < now()) OR (NOT acknowledged AND state = ANY($1))
       ORDER BY updated_at LIMIT $2`,
      [ENTITLED_STATES, limit],
    );
    let updated = 0;
    for (const r of rows) {
      try {
        const sub = await this.play.getSubscription(r.purchase_token);
        await this.store(r.user_id, r.purchase_token, sub);
        if (!sub.acknowledged && ENTITLED_STATES.includes(sub.state)) {
          await this.play.acknowledge(sub.productId, r.purchase_token);
          await this.db.query('UPDATE subscriptions SET acknowledged = true WHERE purchase_token = $1', [r.purchase_token]);
        }
        if (sub.state !== r.state) await this.event(r.user_id, r.purchase_token, `reconciled_${sub.state}`, { from: r.state });
        updated++;
      } catch (e) {
        this.log.warn(`Reconcile failed for one subscription: ${e}`);
      }
    }
    return { checked: rows.length, updated };
  }

  /**
   * Support's "Re-check with Google Play" for one user: asks Play about each of their subscriptions
   * now, instead of waiting for a notification or the nightly check. Throws if Play can't be reached.
   */
  async recheckUser(userId: string) {
    const { rows } = await this.db.query(
      "SELECT purchase_token, state FROM subscriptions WHERE user_id = $1 AND state <> 'replaced' ORDER BY created_at DESC LIMIT 10",
      [userId],
    );
    const changes: { plan: string | null; from: string; to: string }[] = [];
    for (const r of rows) {
      const sub = await this.fetch(r.purchase_token);
      await this.store(userId, r.purchase_token, sub);
      if (!sub.acknowledged && ENTITLED_STATES.includes(sub.state)) {
        await this.play.acknowledge(sub.productId, r.purchase_token);
        await this.db.query('UPDATE subscriptions SET acknowledged = true WHERE purchase_token = $1', [r.purchase_token]);
      }
      if (sub.state !== r.state) {
        changes.push({ plan: sub.basePlanId, from: r.state, to: sub.state });
        await this.event(userId, r.purchase_token, `rechecked_${sub.state}`, { from: r.state });
      }
    }
    return { checked: rows.length, changes };
  }
}
