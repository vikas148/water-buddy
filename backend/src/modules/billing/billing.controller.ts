import { Body, Controller, ForbiddenException, Get, Headers, HttpCode, Post, Query, UseGuards } from '@nestjs/common';
import { IsInt, IsOptional, IsString, Length, MaxLength, Min } from 'class-validator';
import { timingSafeEqual } from 'node:crypto';
import { CurrentUser } from '../../common/decorators/current-user.decorator';
import { AuthUser, FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { BillingService } from './billing.service';

class VerifyDto {
  @IsString()
  @MaxLength(100)
  productId: string;

  @IsString()
  @Length(10, 4096)
  purchaseToken: string;

  /** The price the paywall showed, for revenue estimates only. */
  @IsOptional()
  @IsInt()
  @Min(0)
  priceMicros?: number;

  @IsOptional()
  @IsString()
  @Length(3, 3)
  currency?: string;
}

/** Constant-time compare of a shared secret; false when the secret isn't configured. */
function secretMatches(given: string | undefined, expected: string | undefined) {
  if (!given || !expected) return false;
  const a = Buffer.from(given);
  const b = Buffer.from(expected);
  return a.length === b.length && timingSafeEqual(a, b);
}

@Controller('v1/billing')
export class BillingController {
  constructor(private readonly billing: BillingService) {}

  /** After a purchase (and on Restore): checks it with Play and grants Premium. */
  @UseGuards(FirebaseAuthGuard)
  @Post('verify')
  @HttpCode(200)
  verify(@CurrentUser() user: AuthUser, @Body() body: VerifyDto) {
    return this.billing.verify(user.id, body.productId, body.purchaseToken, { micros: body.priceMicros, currency: body.currency });
  }

  /** After buying a Droplet pack (and when the app finds an unfinished one): adds the Droplets once. */
  @UseGuards(FirebaseAuthGuard)
  @Post('verify-product')
  @HttpCode(200)
  verifyProduct(@CurrentUser() user: AuthUser, @Body() body: VerifyDto) {
    return this.billing.verifyProduct(user.id, body.productId, body.purchaseToken, { micros: body.priceMicros, currency: body.currency });
  }

  @UseGuards(FirebaseAuthGuard)
  @Get('entitlement')
  entitlement(@CurrentUser() user: AuthUser) {
    return this.billing.entitlement(user.id);
  }

  /**
   * Pub/Sub push endpoint for Play's real-time developer notifications:
   * https://<api>/v1/billing/rtdn?token=<RTDN_TOKEN>.
   */
  @Post('rtdn')
  @HttpCode(200)
  rtdn(@Query('token') token: string | undefined, @Body() body: { message?: { data?: string } }) {
    if (!secretMatches(token, process.env.RTDN_TOKEN)) throw new ForbiddenException();
    return this.billing.handleNotification(body);
  }

  /** Nightly from Cloud Scheduler, with the header X-Cron-Token: <CRON_TOKEN>. */
  @Post('reconcile')
  @HttpCode(200)
  reconcile(@Headers('x-cron-token') token: string | undefined) {
    if (!secretMatches(token, process.env.CRON_TOKEN)) throw new ForbiddenException();
    return this.billing.reconcile();
  }
}
