import { Module } from '@nestjs/common';
import { AdminCampaignsController, CampaignsController } from './campaigns.controller';
import { CampaignsService } from './campaigns.service';

/** Push campaigns from the admin panel (PushService comes from the global NotificationsModule). */
@Module({
  controllers: [AdminCampaignsController, CampaignsController],
  providers: [CampaignsService],
  exports: [CampaignsService],
})
export class CampaignsModule {}
