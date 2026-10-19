import { Module } from '@nestjs/common';
import { BillingModule } from '../billing/billing.module';
import { LogsModule } from '../logs/logs.module';
import { AdminAdsController, AdsController } from './ads.controller';
import { AdsService } from './ads.service';

@Module({
  imports: [BillingModule, LogsModule],
  controllers: [AdsController, AdminAdsController],
  providers: [AdsService],
  exports: [AdsService],
})
export class AdsModule {}
