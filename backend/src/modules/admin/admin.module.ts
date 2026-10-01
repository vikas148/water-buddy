import { Module } from '@nestjs/common';
import { AppConfigModule } from '../app-config/app-config.module';
import { BillingModule } from '../billing/billing.module';
import { CampaignsModule } from '../campaigns/campaigns.module';
import { LogsModule } from '../logs/logs.module';
import { UsersModule } from '../users/users.module';
import { AdminBillingService } from './admin-billing.service';
import { AdminContentService } from './admin-content.service';
import { AdminLogsService } from './admin-logs.service';
import { AdminRevenueService } from './admin-revenue.service';
import { AdminSocialService } from './admin-social.service';
import { AdminUsersService } from './admin-users.service';
import { AdminsService } from './admins.service';
import { AdminAdminsController } from './controllers/admins.controller';
import { AdminExperimentsController, AdminPaymentsController } from './controllers/billing.controller';
import { AdminConfigController } from './controllers/config.controller';
import { AdminDashboardController } from './controllers/dashboard.controller';
import { AdminFlagsController } from './controllers/flags.controller';
import { AdminLogsController, AdminRevenueController } from './controllers/insights.controller';
import { AdminMeController } from './controllers/me.controller';
import { AdminMessagesController } from './controllers/messages.controller';
import { AdminUsersController } from './controllers/users.controller';
import { AdminPetsController, AdminReportsController } from './controllers/social.controller';
import { DashboardService } from './dashboard.service';

/**
 * Admin-only API (/admin/*), consumed by the Next.js panel.
 * Every route has a server-side role check (never trust the UI) and changes go to audit_log.
 * Artwork lives in the art module.
 */
@Module({
  imports: [AppConfigModule, UsersModule, LogsModule, BillingModule, CampaignsModule],
  controllers: [
    AdminMeController,
    AdminDashboardController,
    AdminFlagsController,
    AdminMessagesController,
    AdminConfigController,
    AdminUsersController,
    AdminAdminsController,
    AdminPetsController,
    AdminReportsController,
    AdminPaymentsController,
    AdminExperimentsController,
    AdminRevenueController,
    AdminLogsController,
  ],
  providers: [
    AdminContentService,
    AdminUsersService,
    AdminSocialService,
    AdminBillingService,
    AdminRevenueService,
    AdminLogsService,
    DashboardService,
    AdminsService,
  ],
})
export class AdminModule {}
