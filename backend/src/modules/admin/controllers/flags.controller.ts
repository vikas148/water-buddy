import { Body, Controller, Get, Param, Patch, Post, UseGuards } from '@nestjs/common';
import { IsBoolean, IsInt, IsObject, IsOptional, IsString, Max, MaxLength, Min, MinLength } from 'class-validator';
import { CurrentAdmin } from '../../../common/decorators/current-admin.decorator';
import { Roles } from '../../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../../common/guards/admin-auth.guard';
import { AdminContentService } from '../admin-content.service';

class FlagChangeDto {
  @IsOptional()
  @IsString()
  @MaxLength(300)
  description?: string;

  @IsOptional()
  @IsBoolean()
  enabled?: boolean;

  @IsOptional()
  @IsInt()
  @Min(0)
  @Max(100)
  rolloutPct?: number;

  /** Checked by validateRules, which gives readable messages. */
  @IsOptional()
  @IsObject()
  rules?: Record<string, unknown>;

  /** Why: shown in the audit log. */
  @IsString()
  @MinLength(3)
  @MaxLength(300)
  reason: string;
}

class CreateFlagDto extends FlagChangeDto {
  @IsString()
  key: string;
}

/** Feature launches: on/off, rollout %, targeting by country, app version and testers, kill switch. */
@UseGuards(AdminAuthGuard)
@Controller('admin/flags')
export class AdminFlagsController {
  constructor(private readonly content: AdminContentService) {}

  @Get()
  @Roles('owner', 'admin', 'analyst')
  list() {
    return this.content.listFlags();
  }

  @Post()
  @Roles('owner', 'admin')
  create(@Body() body: CreateFlagDto, @CurrentAdmin() admin: AdminUser) {
    return this.content.createFlag(body, admin);
  }

  @Patch(':key')
  @Roles('owner', 'admin')
  update(@Param('key') key: string, @Body() body: FlagChangeDto, @CurrentAdmin() admin: AdminUser) {
    return this.content.updateFlag(key, body, admin);
  }
}
