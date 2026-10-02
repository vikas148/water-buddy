import { Module } from '@nestjs/common';
import { BillingModule } from '../billing/billing.module';
import { WaitlistModule } from '../waitlist/waitlist.module';
import { AppConfigController } from './app-config.controller';
import { AppConfigService } from './app-config.service';

@Module({
  imports: [BillingModule, WaitlistModule],
  controllers: [AppConfigController],
  providers: [AppConfigService],
  exports: [AppConfigService],
})
export class AppConfigModule {}
