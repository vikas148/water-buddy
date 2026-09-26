import { Controller, Get, UseGuards } from '@nestjs/common';
import { FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { StatsService } from './stats.service';

@UseGuards(FirebaseAuthGuard)
@Controller('v1/stats')
export class StatsController {
  constructor(private readonly service: StatsService) {}

  @Get()
  getStats() {
    return this.service.getStats();
  }
}
