import { Body, Controller, Delete, Get, Param, Patch, Post, Query, UseGuards } from '@nestjs/common';
import { IsBoolean, IsInt, IsOptional, IsString, MaxLength } from 'class-validator';
import { CurrentAdmin } from '../../../common/decorators/current-admin.decorator';
import { Roles } from '../../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../../common/guards/admin-auth.guard';
import { AdminContentService } from '../admin-content.service';

/** Detailed checks (moods, kinds, length, no-shaming words) are in AdminContentService. */
class MessageDto {
  @IsOptional() @IsString() @MaxLength(30) species?: string;
  @IsOptional() @IsString() @MaxLength(20) mood?: string;
  @IsOptional() @IsString() @MaxLength(5) locale?: string;
  @IsOptional() @IsString() @MaxLength(20) kind?: string;
  @IsOptional() @IsString() @MaxLength(300) text?: string;
  @IsOptional() @IsInt() weight?: number;
  @IsOptional() @IsBoolean() active?: boolean;
}

/** Funny lines per species, mood and language. Inactive or weight-0 lines are never sent to phones. */
@UseGuards(AdminAuthGuard)
@Roles('owner', 'admin', 'content')
@Controller('admin/messages')
export class AdminMessagesController {
  constructor(private readonly content: AdminContentService) {}

  @Get()
  list(@Query('species') species?: string, @Query('locale') locale?: string, @Query('kind') kind?: string) {
    return this.content.listMessages({ species, locale, kind });
  }

  @Post()
  create(@Body() body: MessageDto, @CurrentAdmin() admin: AdminUser) {
    return this.content.createMessage(body, admin);
  }

  @Patch(':id')
  update(@Param('id') id: string, @Body() body: MessageDto, @CurrentAdmin() admin: AdminUser) {
    return this.content.updateMessage(id, body, admin);
  }

  @Delete(':id')
  remove(@Param('id') id: string, @CurrentAdmin() admin: AdminUser) {
    return this.content.deleteMessage(id, admin);
  }
}
