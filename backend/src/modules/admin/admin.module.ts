import { Module } from '@nestjs/common';
import { AppConfigModule } from '../app-config/app-config.module';
import { LogsModule } from '../logs/logs.module';
import { UsersModule } from '../users/users.module';
import { AdminContentService } from './admin-content.service';
import { AdminSocialService } from './admin-social.service';
import { AdminUsersService } from './admin-users.service';
import { AdminsService } from './admins.service';
import { AdminAdminsController } from './controllers/admins.controller';
import { AdminConfigController } from './controllers/config.controller';
import { AdminDashboardController } from './controllers/dashboard.controller';
import { AdminFlagsController } from './controllers/flags.controller';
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
  imports: [AppConfigModule, UsersModule, LogsModule],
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
  ],
  providers: [AdminContentService, AdminUsersService, AdminSocialService, DashboardService, AdminsService],
})
export class AdminModule {}
