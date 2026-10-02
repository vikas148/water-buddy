import { Body, Controller, Delete, Get, Header, HttpCode, Module, Param, ParseUUIDPipe, Post, Query, Req, UseGuards } from '@nestjs/common';
import { IsEmail, IsIn, IsOptional, IsString, MaxLength } from 'class-validator';
import { Request } from 'express';
import { CurrentAdmin } from '../../common/decorators/current-admin.decorator';
import { Roles } from '../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../common/guards/admin-auth.guard';
import { WaitlistService } from './waitlist.service';

class JoinDto {
  @IsEmail()
  @MaxLength(254)
  email: string;

  @IsOptional()
  @IsString()
  @MaxLength(60)
  name?: string;

  @IsIn(['koi', 'olli'])
  buddy: 'koi' | 'olli';

  /** Android launches first; iPhone people hear when it's on iPhone. */
  @IsOptional()
  @IsIn(['android', 'iphone'])
  platform?: 'android' | 'iphone';

  @IsOptional()
  @IsString()
  @MaxLength(64)
  source?: string;

  @IsOptional()
  @IsString()
  @MaxLength(32)
  ref?: string;

  /** Hidden on the page; only bots fill it in. */
  @IsOptional()
  @IsString()
  @MaxLength(200)
  website?: string;
}

/** The first address in X-Forwarded-For is the visitor (Firebase Hosting and Cloud Run add theirs after). */
const clientIp = (req: Request) => (req.headers['x-forwarded-for']?.toString().split(',')[0] ?? req.ip ?? '').trim() || 'unknown';

/** Public: the waitlist page (web/) posts here, through Firebase Hosting. No account needed. */
@Controller('v1/waitlist')
export class WaitlistController {
  constructor(private readonly waitlist: WaitlistService) {}

  @Post()
  @HttpCode(200)
  join(@Body() body: JoinDto, @Req() req: Request) {
    // A bot filled the hidden field: look successful, store nothing.
    if (body.website) return { position: 0, refCode: '', alreadyJoined: false };
    return this.waitlist.join(body, clientIp(req));
  }

  /** "Join N others", cached for a minute by the CDN. */
  @Get('count')
  @Header('Cache-Control', 'public, max-age=60, s-maxage=60')
  count() {
    return this.waitlist.count();
  }
}

@UseGuards(AdminAuthGuard)
@Controller('admin/waitlist')
export class AdminWaitlistController {
  constructor(private readonly waitlist: WaitlistService) {}

  @Get()
  @Roles('owner', 'admin', 'analyst', 'support')
  summary(@Query('q') q?: string) {
    return this.waitlist.summary(q);
  }

  @Get('waitlist.csv')
  @Roles('owner', 'admin', 'analyst')
  @Header('Content-Type', 'text/csv; charset=utf-8')
  csv() {
    return this.waitlist.csv();
  }

  @Delete(':id')
  @Roles('owner', 'admin', 'support')
  remove(@Param('id', ParseUUIDPipe) id: string, @CurrentAdmin() admin: AdminUser) {
    return this.waitlist.remove(id, admin);
  }
}

@Module({
  controllers: [WaitlistController, AdminWaitlistController],
  providers: [WaitlistService],
  exports: [WaitlistService],
})
export class WaitlistModule {}
