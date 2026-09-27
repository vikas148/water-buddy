import { Controller, Get, UseGuards } from '@nestjs/common';
import { Roles } from '../../../common/decorators/roles.decorator';
import { AdminAuthGuard } from '../../../common/guards/admin-auth.guard';
import { DashboardService } from '../dashboard.service';

@UseGuards(AdminAuthGuard)
@Roles('owner', 'admin', 'analyst')
@Controller('admin/dashboard')
export class AdminDashboardController {
  constructor(private readonly dashboard: DashboardService) {}

  @Get()
  get() {
    return this.dashboard.summary();
  }
}
