import { Controller, Post, UseGuards } from '@nestjs/common';
import { FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { LogsService } from './logs.service';

@UseGuards(FirebaseAuthGuard)
@Controller('v1')
export class LogsController {
  constructor(private readonly service: LogsService) {}

  // Colon is escaped so Express treats "logs:batch" as a literal path, not a route param.
  @Post('logs\:batch')
  batchUpsert() {
    return this.service.batchUpsert();
  }
}
