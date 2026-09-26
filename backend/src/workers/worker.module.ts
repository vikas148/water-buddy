import { Module } from '@nestjs/common';
import { ConfigModule } from '@nestjs/config';
import { DatabaseModule } from '../infra/database/database.module';
import { RedisModule } from '../infra/redis/redis.module';
import { NotificationsModule } from '../modules/notifications/notifications.module';
import { PushProcessor } from './push.processor';
import { BillingProcessor } from './billing.processor';
import { StreaksProcessor } from './streaks.processor';
import { MaintenanceProcessor } from './maintenance.processor';

// TODO: wire each processor to a BullMQ Worker on its queue (see infra/queue/queues.ts).
@Module({
  imports: [ConfigModule.forRoot({ isGlobal: true }), DatabaseModule, RedisModule, NotificationsModule],
  providers: [PushProcessor, BillingProcessor, StreaksProcessor, MaintenanceProcessor],
})
export class WorkerModule {}
