import { Module } from '@nestjs/common';
import { ConfigModule } from '@nestjs/config';
import { DatabaseModule } from './infra/database/database.module';
import { FirebaseModule } from './infra/firebase/token-verifier';
import { StorageModule } from './infra/storage/object-storage';
import { AuditModule } from './common/audit/audit.service';
import { ServerLogsModule } from './common/server-logs/server-logs.service';
import { ArtModule } from './modules/art/art.module';
import { RedisModule } from './infra/redis/redis.module';
import { AuthModule } from './modules/auth/auth.module';
import { UsersModule } from './modules/users/users.module';
import { LogsModule } from './modules/logs/logs.module';
import { StatsModule } from './modules/stats/stats.module';
import { AppConfigModule } from './modules/app-config/app-config.module';
import { PetsModule } from './modules/pets/pets.module';
import { FriendsModule } from './modules/friends/friends.module';
import { BillingModule } from './modules/billing/billing.module';
import { CampaignsModule } from './modules/campaigns/campaigns.module';
import { DevicesModule } from './modules/devices/devices.module';
import { AdminModule } from './modules/admin/admin.module';
import { NotificationsModule } from './modules/notifications/push';
import { HealthModule } from './modules/health/health.controller';
import { LegalModule } from './modules/legal/legal.controller';

/** Modular monolith: each module owns its tables so it can become its own service later. */
@Module({
  imports: [
    ConfigModule.forRoot({ isGlobal: true }),
    DatabaseModule,
    FirebaseModule,
    StorageModule,
    AuditModule,
    ServerLogsModule,
    ArtModule,
    RedisModule,
    AuthModule,
    UsersModule,
    LogsModule,
    StatsModule,
    AppConfigModule,
    PetsModule,
    FriendsModule,
    BillingModule,
    DevicesModule,
    AdminModule,
    NotificationsModule,
    CampaignsModule,
    HealthModule,
    LegalModule,
  ],
})
export class AppModule {}
