import { Body, Controller, Get, HttpCode, Post, Query, UseGuards } from '@nestjs/common';
import { Type } from 'class-transformer';
import {
  ArrayMaxSize,
  IsArray,
  IsBoolean,
  IsIn,
  IsInt,
  IsISO8601,
  IsOptional,
  IsUUID,
  Max,
  Min,
  ValidateNested,
} from 'class-validator';
import { CurrentUser } from '../../common/decorators/current-user.decorator';
import { AuthUser, FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { LogsService, MAX_BATCH } from './logs.service';

export const LOG_SOURCES = ['APP', 'NOTIFICATION', 'OVERLAY', 'WIDGET'] as const;

export class LogDto {
  @IsUUID()
  id: string;

  @IsInt()
  @Min(1)
  @Max(5000)
  amountMl: number;

  @IsISO8601({ strict: true })
  loggedAt: string;

  @IsIn(LOG_SOURCES)
  source: (typeof LOG_SOURCES)[number];

  /** True when the user removed this drink on the device. */
  @IsOptional()
  @IsBoolean()
  deleted?: boolean;
}

export class LogBatchDto {
  @IsArray()
  @ArrayMaxSize(MAX_BATCH)
  @ValidateNested({ each: true })
  @Type(() => LogDto)
  logs: LogDto[];
}

@UseGuards(FirebaseAuthGuard)
@Controller('v1')
export class LogsController {
  constructor(private readonly service: LogsService) {}

  /** Restoring history on a new phone: newest first, 500 a page; pass the last loggedAt as `before`. */
  @Get('logs')
  list(@CurrentUser() user: AuthUser, @Query('before') before?: string) {
    return this.service.list(user.id, before, 500);
  }

  // Colon is escaped so Express treats "logs:batch" as a literal path, not a route param.
  @Post('logs\\:batch')
  @HttpCode(200)
  batchUpsert(@CurrentUser() user: AuthUser, @Body() body: LogBatchDto) {
    return this.service.batchUpsert(user.id, body.logs);
  }
}
