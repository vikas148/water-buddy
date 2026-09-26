import { Module } from '@nestjs/common';
import { FcmService } from './fcm.service';
import { FrequencyCapService } from './frequency-cap.service';

/** One notification service for nudges, social notifications and admin campaigns, with shared caps. */
@Module({
  providers: [FcmService, FrequencyCapService],
  exports: [FcmService, FrequencyCapService],
})
export class NotificationsModule {}
