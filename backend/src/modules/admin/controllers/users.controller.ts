import { Controller, Get, Param, Post, Query, UseGuards } from '@nestjs/common';
import { AdminAuthGuard } from '../../../common/guards/admin-auth.guard';
import { Roles } from '../../../common/decorators/roles.decorator';

@UseGuards(AdminAuthGuard)
@Controller('admin/users')
export class AdminUsersController {
  @Get()
  @Roles('owner', 'admin', 'support')
  search(@Query('q') q: string) {
    return [];
  }

  @Get(':id')
  @Roles('owner', 'admin', 'support')
  get(@Param('id') id: string) {
    return {};
  }

  /** suspend | unsuspend | reset-streak | grant-droplets | grant-premium | force-logout | delete. Reason required. */
  @Post(':id/actions')
  @Roles('owner', 'admin', 'support')
  act(@Param('id') id: string) {
    return {};
  }
}
