import { Body, Controller, Delete, ForbiddenException, Get, Headers, HttpCode, Param, Patch, Post, Query, UseGuards } from '@nestjs/common';
import { IsIn, IsObject, IsOptional, IsString, MaxLength, MinLength } from 'class-validator';
import { CurrentAdmin } from '../../common/decorators/current-admin.decorator';
import { CurrentUser } from '../../common/decorators/current-user.decorator';
import { Roles } from '../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../common/guards/admin-auth.guard';
import { AuthUser, FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { secretMatches } from '../../common/secrets';
import { Audience, CampaignsService, LINKS } from './campaigns.service';

/** Checked in detail (lengths, copy rules, audience) by CampaignsService, which gives readable messages. */
class CampaignDto {
  @IsOptional() @IsString() @MaxLength(200) title?: string;
  @IsOptional() @IsString() @MaxLength(1000) body?: string;
  @IsOptional() @IsIn([...LINKS, null]) link?: string | null;
  @IsOptional() @IsObject() audience?: Audience;
}

class AudienceDto {
  @IsOptional() @IsObject() audience?: Audience;
}

class TestDto {
  /** A user ID or the Support ID shown in the app (More). */
  @IsString() @MinLength(3) @MaxLength(128) user: string;
}

class ScheduleDto {
  @IsString() at: string;
}

/** Push campaigns: write, pick who gets it, test on your phone, schedule or send, and see how it did. */
@UseGuards(AdminAuthGuard)
@Roles('owner', 'admin', 'content')
@Controller('admin/campaigns')
export class AdminCampaignsController {
  constructor(private readonly campaigns: CampaignsService) {}

  /** kind=campaign or kind=direct (messages sent from the user pages); both by default. */
  @Get()
  list(@Query('kind') kind?: string) {
    return this.campaigns.list(kind);
  }

  @Post()
  create(@Body() body: CampaignDto, @CurrentAdmin() admin: AdminUser) {
    return this.campaigns.create(body, admin);
  }

  /** Countries with active users, for the audience picker. */
  @Get('countries')
  countries() {
    return this.campaigns.countries();
  }

  /** How many people an audience reaches (before saving). */
  @Post('estimate')
  @HttpCode(200)
  estimate(@Body() body: AudienceDto) {
    return this.campaigns.estimate(body.audience);
  }

  @Get(':id')
  get(@Param('id') id: string) {
    return this.campaigns.get(id);
  }

  @Patch(':id')
  update(@Param('id') id: string, @Body() body: CampaignDto, @CurrentAdmin() admin: AdminUser) {
    return this.campaigns.update(id, body, admin);
  }

  @Delete(':id')
  remove(@Param('id') id: string, @CurrentAdmin() admin: AdminUser) {
    return this.campaigns.remove(id, admin);
  }

  @Post(':id/test')
  @HttpCode(200)
  test(@Param('id') id: string, @Body() body: TestDto, @CurrentAdmin() admin: AdminUser) {
    return this.campaigns.test(id, body.user, admin);
  }

  @Post(':id/schedule')
  @HttpCode(200)
  schedule(@Param('id') id: string, @Body() body: ScheduleDto, @CurrentAdmin() admin: AdminUser) {
    return this.campaigns.schedule(id, body.at, admin);
  }

  @Post(':id/send')
  @HttpCode(200)
  send(@Param('id') id: string, @CurrentAdmin() admin: AdminUser) {
    return this.campaigns.sendNow(id, admin);
  }

  @Post(':id/continue')
  @HttpCode(200)
  continueSending(@Param('id') id: string) {
    return this.campaigns.continueSending(id);
  }

  @Post(':id/cancel')
  @HttpCode(200)
  cancel(@Param('id') id: string, @CurrentAdmin() admin: AdminUser) {
    return this.campaigns.cancel(id, admin);
  }
}

@Controller('v1/campaigns')
export class CampaignsController {
  constructor(private readonly campaigns: CampaignsService) {}

  /** Every few minutes from Cloud Scheduler, with the header X-Cron-Token: <CRON_TOKEN>. */
  @Post('run')
  @HttpCode(200)
  run(@Headers('x-cron-token') token: string | undefined) {
    if (!secretMatches(token, process.env.CRON_TOKEN)) throw new ForbiddenException();
    return this.campaigns.runDue();
  }

  /** The app tells us a campaign push was tapped. */
  @UseGuards(FirebaseAuthGuard)
  @Post(':id/opened')
  @HttpCode(200)
  opened(@Param('id') id: string, @CurrentUser() user: AuthUser) {
    return this.campaigns.opened(user.id, id);
  }
}
