import { Body, Controller, Get, HttpCode, Param, Post, Query, UseGuards } from '@nestjs/common';
import { IsIn, IsInt, IsOptional, IsString, MaxLength, MinLength } from 'class-validator';
import { CurrentAdmin } from '../../../common/decorators/current-admin.decorator';
import { Roles } from '../../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../../common/guards/admin-auth.guard';
import { AdminUsersService, USER_ACTIONS, UserAction } from '../admin-users.service';

class ReasonDto {
  @IsString()
  @MinLength(3)
  @MaxLength(300)
  reason: string;
}

class ActionDto extends ReasonDto {
  @IsIn(USER_ACTIONS)
  action: UserAction;

  /** Droplets for grant-droplets, days for grant-premium. */
  @IsOptional()
  @IsInt()
  amount?: number;
}

class NoteDto {
  @IsString()
  @MinLength(1)
  @MaxLength(2000)
  text: string;
}

/** Support: search, profile (personal fields masked), actions with a reason, notes. */
@UseGuards(AdminAuthGuard)
@Roles('owner', 'admin', 'support')
@Controller('admin/users')
export class AdminUsersController {
  constructor(private readonly users: AdminUsersService) {}

  @Get()
  search(@Query('q') q?: string, @Query('status') status?: string) {
    return this.users.search(q, status);
  }

  @Get(':id')
  get(@Param('id') id: string) {
    return this.users.detail(id);
  }

  @Post(':id/reveal')
  @HttpCode(200)
  reveal(@Param('id') id: string, @Body() body: ReasonDto, @CurrentAdmin() admin: AdminUser) {
    return this.users.reveal(id, body.reason, admin);
  }

  /**
   * suspend | unsuspend | force-logout | grant-droplets | clear-name | grant-premium | revoke-premium | delete
   * (delete: owner and admin only).
   */
  @Post(':id/actions')
  @HttpCode(200)
  act(@Param('id') id: string, @Body() body: ActionDto, @CurrentAdmin() admin: AdminUser) {
    return this.users.act(id, body.action, body.reason, admin, body.amount);
  }

  @Post(':id/notes')
  note(@Param('id') id: string, @Body() body: NoteDto, @CurrentAdmin() admin: AdminUser) {
    return this.users.addNote(id, body.text, admin);
  }
}
