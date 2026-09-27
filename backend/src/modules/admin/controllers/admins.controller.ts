import { Body, Controller, Delete, Get, Param, Patch, Post, Query, UseGuards } from '@nestjs/common';
import { IsIn, IsString } from 'class-validator';
import { CurrentAdmin } from '../../../common/decorators/current-admin.decorator';
import { AdminRole, Roles } from '../../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../../common/guards/admin-auth.guard';
import { AdminsService, ROLES } from '../admins.service';

class RoleDto {
  @IsIn(ROLES)
  role: AdminRole;
}

class AddAdminDto extends RoleDto {
  @IsString()
  email: string;
}

/** Only owners can see or change who has access, and read the audit log. */
@UseGuards(AdminAuthGuard)
@Roles('owner')
@Controller('admin')
export class AdminAdminsController {
  constructor(private readonly admins: AdminsService) {}

  @Get('admins')
  list() {
    return this.admins.list();
  }

  @Post('admins')
  add(@Body() body: AddAdminDto, @CurrentAdmin() admin: AdminUser) {
    return this.admins.add(body.email, body.role, admin);
  }

  @Patch('admins/:id')
  changeRole(@Param('id') id: string, @Body() body: RoleDto, @CurrentAdmin() admin: AdminUser) {
    return this.admins.changeRole(id, body.role, admin);
  }

  @Delete('admins/:id')
  remove(@Param('id') id: string, @CurrentAdmin() admin: AdminUser) {
    return this.admins.remove(id, admin);
  }

  @Get('audit')
  audit(@Query('action') action?: string, @Query('target') target?: string, @Query('before') before?: string) {
    return this.admins.auditLog({ action, target, before });
  }
}
