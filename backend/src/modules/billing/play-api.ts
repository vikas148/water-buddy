import { Injectable, Logger } from '@nestjs/common';
import { androidpublisher, auth } from '@googleapis/androidpublisher';

/** What we need to know about a subscription purchase, from purchases.subscriptionsv2.get. */
export interface PlaySubscription {
  /** active | canceled | grace | on_hold | paused | expired | pending | pending_canceled | unknown */
  state: string;
  productId: string;
  basePlanId: string | null;
  offerId: string | null;
  expiresAt: Date | null;
  autoRenew: boolean;
  acknowledged: boolean;
  inTrial: boolean;
  latestOrderId: string | null;
  linkedPurchaseToken: string | null;
  startedAt: Date | null;
}

/** A one-time product purchase (Droplet packs), from purchases.products.get. */
export interface PlayProductPurchase {
  state: 'purchased' | 'canceled' | 'pending';
  consumed: boolean;
  orderId: string | null;
  quantity: number;
}

/** Google Play Developer API. Abstract so tests don't call Google. */
export abstract class PlayApi {
  abstract getSubscription(purchaseToken: string): Promise<PlaySubscription>;
  abstract acknowledge(productId: string, purchaseToken: string): Promise<void>;
  abstract getProductPurchase(productId: string, purchaseToken: string): Promise<PlayProductPurchase>;
  /** Marks a consumable as used, so it can be bought again (and counts as acknowledged). */
  abstract consumeProduct(productId: string, purchaseToken: string): Promise<void>;
}

const STATES: Record<string, string> = {
  SUBSCRIPTION_STATE_ACTIVE: 'active',
  SUBSCRIPTION_STATE_CANCELED: 'canceled',
  SUBSCRIPTION_STATE_IN_GRACE_PERIOD: 'grace',
  SUBSCRIPTION_STATE_ON_HOLD: 'on_hold',
  SUBSCRIPTION_STATE_PAUSED: 'paused',
  SUBSCRIPTION_STATE_EXPIRED: 'expired',
  SUBSCRIPTION_STATE_PENDING: 'pending',
  SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED: 'pending_canceled',
};

/**
 * Needs a service account invited in Play Console (Users and permissions) with "View financial
 * data" and "Manage orders and subscriptions": the API's own service account on Cloud Run, or
 * GOOGLE_APPLICATION_CREDENTIALS locally. PLAY_PACKAGE_NAME is the app's package.
 */
@Injectable()
export class GooglePlayApi extends PlayApi {
  private readonly log = new Logger(GooglePlayApi.name);
  private readonly packageName = process.env.PLAY_PACKAGE_NAME ?? 'com.waterbuddy';
  private readonly publisher = androidpublisher({
    version: 'v3',
    auth: new auth.GoogleAuth({ scopes: ['https://www.googleapis.com/auth/androidpublisher'] }),
  });

  async getSubscription(purchaseToken: string): Promise<PlaySubscription> {
    const { data } = await this.publisher.purchases.subscriptionsv2.get({ packageName: this.packageName, token: purchaseToken });
    const item = data.lineItems?.[0];
    const phase = (item as { offerPhase?: { freeTrial?: object } } | undefined)?.offerPhase;
    return {
      state: STATES[data.subscriptionState ?? ''] ?? 'unknown',
      productId: item?.productId ?? '',
      basePlanId: item?.offerDetails?.basePlanId ?? null,
      offerId: item?.offerDetails?.offerId ?? null,
      expiresAt: item?.expiryTime ? new Date(item.expiryTime) : null,
      autoRenew: item?.autoRenewingPlan?.autoRenewEnabled ?? false,
      acknowledged: data.acknowledgementState === 'ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED',
      inTrial: Boolean(phase?.freeTrial) || /trial/i.test(item?.offerDetails?.offerId ?? ''),
      latestOrderId: item?.latestSuccessfulOrderId ?? null,
      linkedPurchaseToken: data.linkedPurchaseToken ?? null,
      startedAt: data.startTime ? new Date(data.startTime) : null,
    };
  }

  async getProductPurchase(productId: string, purchaseToken: string): Promise<PlayProductPurchase> {
    const { data } = await this.publisher.purchases.products.get({ packageName: this.packageName, productId, token: purchaseToken });
    return {
      // 0 purchased, 1 canceled, 2 pending.
      state: data.purchaseState === 0 ? 'purchased' : data.purchaseState === 2 ? 'pending' : 'canceled',
      consumed: data.consumptionState === 1,
      orderId: data.orderId ?? null,
      quantity: data.quantity ?? 1,
    };
  }

  async consumeProduct(productId: string, purchaseToken: string) {
    await this.publisher.purchases.products.consume({ packageName: this.packageName, productId, token: purchaseToken });
  }

  async acknowledge(productId: string, purchaseToken: string) {
    await this.publisher.purchases.subscriptions.acknowledge({
      packageName: this.packageName,
      subscriptionId: productId,
      token: purchaseToken,
      requestBody: {},
    });
    this.log.log(`Acknowledged ${productId}`);
  }
}
