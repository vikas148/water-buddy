import { Module } from '@nestjs/common';
import { AdminUsersController } from './controllers/users.controller';
import { AdminFlagsController } from './controllers/flags.controller';
import { AuditService } from './audit.service';

/**
 * Admin-only API (/admin/*), consumed by the Next.js panel.
 * Every route has a server-side role check (never trust the UI) and writes to audit_log.
 * TODO: add controllers for dashboard, experiments, payments, pets, messages, campaigns,
 * moderation, app-config and admins as each module is built.
 */
@Module({
  controllers: [AdminUsersController, AdminFlagsController],
  providers: [AuditService],
})
export class AdminModule {}
