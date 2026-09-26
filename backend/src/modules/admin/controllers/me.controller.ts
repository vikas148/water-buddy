import { Controller, Get, UseGuards } from '@nestjs/common';
import { CurrentAdmin } from '../../../common/decorators/current-admin.decorator';
import { AdminAuthGuard, AdminUser } from '../../../common/guards/admin-auth.guard';

/** Who is signed in to the admin panel, and with which role. */
@UseGuards(AdminAuthGuard)
@Controller('admin/me')
export class AdminMeController {
  @Get()
  me(@CurrentAdmin() admin: AdminUser) {
    return { email: admin.email, role: admin.role };
  }
}
