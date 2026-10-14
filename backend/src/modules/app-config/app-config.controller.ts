import { Controller, Get, Headers, Res, UseGuards } from '@nestjs/common';
import type { Response } from 'express';
import { CurrentUser } from '../../common/decorators/current-user.decorator';
import { AuthUser, FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { WaitlistService } from '../waitlist/waitlist.service';
import { AppConfigService } from './app-config.service';

/**
 * Flags (evaluated for this user), message packs and app settings. The app sends
 * If-None-Match and gets 304 when nothing changed. It also reports its version code,
 * region and language, which targeting rules use.
 */
@UseGuards(FirebaseAuthGuard)
@Controller('v1/config')
export class AppConfigController {
  constructor(
    private readonly service: AppConfigService,
    private readonly waitlist: WaitlistService,
  ) {}

  @Get()
  async getConfig(
    @CurrentUser() user: AuthUser,
    @Headers('x-app-version') appVersion: string | undefined,
    @Headers('x-country') country: string | undefined,
    @Headers('accept-language') language: string | undefined,
    @Headers('if-none-match') ifNoneMatch: string | undefined,
    @Res({ passthrough: true }) res: Response,
  ) {
    const version = appVersion && /^\d{1,9}$/.test(appVersion) ? Number(appVersion) : null;
    const region = country && /^[A-Za-z]{2}$/.test(country) ? country.toUpperCase() : null;
    const ctx = { userId: user.id, appVersion: version, country: region, locale: language?.split(',')[0]?.trim() || null };
    // Country rules follow where the user lives (picked in the app), not only what the phone says.
    const home = await this.service.touchUser(ctx);
    // Joined the waitlist with this account's email: the free month starts now (once), and is in this answer.
    await this.waitlist.claimFreePremium(user.id).catch(() => false);
    const { body, etag } = await this.service.configFor({ ...ctx, country: home });
    res.setHeader('ETag', etag);
    res.setHeader('Cache-Control', 'private, no-cache');
    if (ifNoneMatch === etag) {
      res.status(304);
      return;
    }
    return body;
  }
}
