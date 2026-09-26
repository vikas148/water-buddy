import { Controller, Get, UseGuards } from '@nestjs/common';
import { FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { AppConfigService } from './app-config.service';

@UseGuards(FirebaseAuthGuard)
@Controller('v1/config')
export class AppConfigController {
  constructor(private readonly service: AppConfigService) {}

  @Get()
  getConfig() {
    return this.service.getConfig();
  }
}
