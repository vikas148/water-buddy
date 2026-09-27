import { Body, Controller, Get, HttpCode, Post, UseGuards } from '@nestjs/common';
import { IsNumberString, IsObject, IsOptional, IsString, MaxLength, MinLength } from 'class-validator';
import { CurrentAdmin } from '../../../common/decorators/current-admin.decorator';
import { Roles } from '../../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../../common/guards/admin-auth.guard';
import { AdminContentService } from '../admin-content.service';

class SaveConfigDto {
  /** Checked by validateConfigDoc, which gives readable messages. */
  @IsObject()
  doc: Record<string, unknown>;

  @IsOptional()
  @IsString()
  @MaxLength(200)
  note?: string;
}

class PublishConfigDto {
  @IsNumberString()
  versionId: string;

  @IsString()
  @MinLength(3)
  @MaxLength(300)
  reason: string;
}

/** Minimum app version (force update), maintenance banner and goal constants. Saved, then published. */
@UseGuards(AdminAuthGuard)
@Roles('owner', 'admin')
@Controller('admin/config')
export class AdminConfigController {
  constructor(private readonly content: AdminContentService) {}

  @Get()
  get() {
    return this.content.getConfig();
  }

  @Post('versions')
  save(@Body() body: SaveConfigDto, @CurrentAdmin() admin: AdminUser) {
    return this.content.saveConfig(body.doc, body.note, admin);
  }

  @Post('publish')
  @HttpCode(200)
  publish(@Body() body: PublishConfigDto, @CurrentAdmin() admin: AdminUser) {
    return this.content.publishConfig(body.versionId, body.reason, admin);
  }
}
