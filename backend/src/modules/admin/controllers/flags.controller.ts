import { Controller, Get, Param, Patch, Post, UseGuards } from '@nestjs/common';
import { AdminAuthGuard } from '../../../common/guards/admin-auth.guard';
import { Roles } from '../../../common/decorators/roles.decorator';

/** Feature flags: on/off, rollout %, targeting by country / app version / premium / cohort, kill switch. */
@UseGuards(AdminAuthGuard)
@Controller('admin/flags')
export class AdminFlagsController {
  @Get()
  @Roles('owner', 'admin', 'analyst')
  list() {
    return [];
  }

  @Post()
  @Roles('owner', 'admin')
  create() {
    return {};
  }

  @Patch(':key')
  @Roles('owner', 'admin')
  update(@Param('key') key: string) {
    return {};
  }
}
