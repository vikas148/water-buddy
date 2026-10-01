import { Module } from '@nestjs/common';
import { LogsModule } from '../logs/logs.module';
import { BillingController } from './billing.controller';
import { BillingService } from './billing.service';
import { GooglePlayApi, PlayApi } from './play-api';

@Module({
  imports: [LogsModule],
  controllers: [BillingController],
  providers: [BillingService, { provide: PlayApi, useClass: GooglePlayApi }],
  exports: [BillingService],
})
export class BillingModule {}
