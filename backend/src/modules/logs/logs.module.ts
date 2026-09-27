import { Module } from '@nestjs/common';
import { LogsController } from './logs.controller';
import { LogsService } from './logs.service';
import { ProgressService } from './progress.service';

@Module({
  controllers: [LogsController],
  providers: [LogsService, ProgressService],
  exports: [LogsService, ProgressService],
})
export class LogsModule {}
