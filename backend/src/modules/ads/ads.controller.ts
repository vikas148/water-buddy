import { Body, Controller, Get, HttpCode, Post, Put, UseGuards } from '@nestjs/common';
import { IsObject, IsString, MaxLength, MinLength } from 'class-validator';
import { CurrentAdmin } from '../../common/decorators/current-admin.decorator';
import { CurrentUser } from '../../common/decorators/current-user.decorator';
import { Roles } from '../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../common/guards/admin-auth.guard';
import { AuthUser, FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { AdsService } from './ads.service';

/** The app: Droplets for a rewarded ad watched to the end. */
@UseGuards(FirebaseAuthGuard)
@Controller('v1/ads')
export class AdsController {
  constructor(private readonly ads: AdsService) {}

  @Post('reward')
  @HttpCode(200)
  reward(@CurrentUser() user: AuthUser) {
    return this.ads.reward(user.id);
  }
}

class SaveAdsDto {
  /** Checked by validateAdsSettings, which gives readable messages. */
  @IsObject()
  settings: Record<string, unknown>;

  /** Why: shown in the audit log. */
  @IsString()
  @MinLength(3)
  @MaxLength(300)
  reason: string;
}

/** The admin panel's Ads page: where and which ads show; changes apply within seconds. */
@UseGuards(AdminAuthGuard)
@Controller('admin/ads')
export class AdminAdsController {
  constructor(private readonly ads: AdsService) {}

  @Get()
  @Roles('owner', 'admin', 'analyst')
  get() {
    return this.ads.forAdmin();
  }

  @Put()
  @Roles('owner', 'admin')
  save(@Body() body: SaveAdsDto, @CurrentAdmin() admin: AdminUser) {
    return this.ads.save(body.settings, body.reason, admin);
  }
}
