import { Controller, ForbiddenException, Headers, HttpCode, Module, Post } from '@nestjs/common';
import { secretMatches } from '../../common/secrets';
import { MaintenanceService } from './maintenance.service';

@Controller('v1/maintenance')
export class MaintenanceController {
  constructor(private readonly maintenance: MaintenanceService) {}

  /** Daily from Cloud Scheduler, with the header X-Cron-Token: <CRON_TOKEN>. */
  @Post('run')
  @HttpCode(200)
  run(@Headers('x-cron-token') token: string | undefined) {
    if (!secretMatches(token, process.env.CRON_TOKEN)) throw new ForbiddenException();
    return this.maintenance.run();
  }
}

@Module({ controllers: [MaintenanceController], providers: [MaintenanceService] })
export class MaintenanceModule {}
