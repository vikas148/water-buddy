import { Body, Controller, Get, HttpCode, Param, Patch, Post, Query, UseGuards } from '@nestjs/common';
import { IsBoolean, IsIn, IsInt, IsOptional, IsString, MaxLength, ValidateIf } from 'class-validator';
import { CurrentAdmin } from '../../../common/decorators/current-admin.decorator';
import { Roles } from '../../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../../common/guards/admin-auth.guard';
import { AdminSocialService } from '../admin-social.service';

/** Detailed checks (ranges, rarities, Olli stays free) are in AdminSocialService. */
class PetDto {
  @IsOptional() @IsString() @MaxLength(31) slug?: string;
  @IsOptional() @IsIn(['buddy', 'decor']) kind?: string;
  @IsOptional() @IsString() @MaxLength(30) name?: string;
  @IsOptional() @ValidateIf((_, v) => v !== null) @IsString() @MaxLength(30) youngName?: string | null;
  @IsOptional() @IsString() @MaxLength(300) description?: string;
  @IsOptional() @IsString() rarity?: string;
  @IsOptional() @IsInt() price?: number;
  @IsOptional() @IsBoolean() premiumOnly?: boolean;
  @IsOptional() @IsBoolean() active?: boolean;
  @IsOptional() @ValidateIf((_, v) => v !== null) @IsInt() evolvesAtStreak?: number | null;
  @IsOptional() @IsInt() sort?: number;
}

class ResolveDto {
  @IsIn(['resolved', 'dismissed'])
  status: 'resolved' | 'dismissed';

  @IsOptional()
  @IsString()
  @MaxLength(500)
  note?: string;
}

/** Buddies in the collection: names, prices, rarity, evolution. Art is uploaded under Artwork. */
@UseGuards(AdminAuthGuard)
@Roles('owner', 'admin', 'content')
@Controller('admin/pets')
export class AdminPetsController {
  constructor(private readonly social: AdminSocialService) {}

  @Get()
  list() {
    return this.social.listPets();
  }

  @Post()
  create(@Body() body: PetDto, @CurrentAdmin() admin: AdminUser) {
    return this.social.createPet(body, admin);
  }

  @Patch(':slug')
  update(@Param('slug') slug: string, @Body() body: PetDto, @CurrentAdmin() admin: AdminUser) {
    return this.social.updatePet(slug, body, admin);
  }
}

/** Reports about names or nudges. Act on the person from their page in Users. */
@UseGuards(AdminAuthGuard)
@Roles('owner', 'admin', 'support')
@Controller('admin/reports')
export class AdminReportsController {
  constructor(private readonly social: AdminSocialService) {}

  @Get()
  list(@Query('status') status = 'open') {
    return this.social.listReports(['open', 'resolved', 'dismissed', 'all'].includes(status) ? status : 'open');
  }

  @Post(':id')
  @HttpCode(200)
  resolve(@Param('id') id: string, @Body() body: ResolveDto, @CurrentAdmin() admin: AdminUser) {
    return this.social.resolveReport(id, body.status, body.note, admin);
  }
}
