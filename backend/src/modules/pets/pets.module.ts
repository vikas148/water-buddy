import { Module } from '@nestjs/common';
import { BillingModule } from '../billing/billing.module';
import { LogsModule } from '../logs/logs.module';
import { PetsController } from './pets.controller';
import { PetsService } from './pets.service';

@Module({
  imports: [LogsModule, BillingModule],
  controllers: [PetsController],
  providers: [PetsService],
  exports: [PetsService],
})
export class PetsModule {}
