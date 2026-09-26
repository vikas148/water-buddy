import { Module } from '@nestjs/common';
import { ConfigModule } from '@nestjs/config';
import { DatabaseModule } from './infra/database/database.module';
import { FirebaseModule } from './infra/firebase/token-verifier';
import { RedisModule } from './infra/redis/redis.module';
import { AuthModule } from './modules/auth/auth.module';
import { UsersModule } from './modules/users/users.module';
import { LogsModule } from './modules/logs/logs.module';
import { StatsModule } from './modules/stats/stats.module';
import { AppConfigModule } from './modules/app-config/app-config.module';
import { PetsModule } from './modules/pets/pets.module';
import { FriendsModule } from './modules/friends/friends.module';
import { BillingModule } from './modules/billing/billing.module';
import { DevicesModule } from './modules/devices/devices.module';
import { AdminModule } from './modules/admin/admin.module';
import { NotificationsModule } from './modules/notifications/notifications.module';

/** Modular monolith: each module owns its tables so it can become its own service later. */
@Module({
  imports: [
    ConfigModule.forRoot({ isGlobal: true }),
    DatabaseModule,
    FirebaseModule,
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
  ],
})
export class AppModule {}
