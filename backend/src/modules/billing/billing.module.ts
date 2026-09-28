import { Module } from '@nestjs/common';
import { BillingController } from './billing.controller';
import { BillingService } from './billing.service';
import { GooglePlayApi, PlayApi } from './play-api';

@Module({
  controllers: [BillingController],
  providers: [BillingService, { provide: PlayApi, useClass: GooglePlayApi }],
  exports: [BillingService],
})
export class BillingModule {}
