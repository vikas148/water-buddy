import { Body, Controller, Get, Param, Patch, Post, Query, UseGuards } from '@nestjs/common';
import { IsArray, IsBoolean, IsOptional, IsString, MaxLength } from 'class-validator';
import { CurrentAdmin } from '../../../common/decorators/current-admin.decorator';
import { Roles } from '../../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../../common/guards/admin-auth.guard';
import { AdminBillingService } from '../admin-billing.service';

/** Checked in detail by validateVariants, which gives readable messages. */
class ExperimentDto {
  @IsOptional() @IsString() @MaxLength(41) key?: string;
  @IsOptional() @IsString() @MaxLength(300) description?: string;
  @IsOptional() @IsArray() variants?: unknown[];
  @IsOptional() @IsBoolean() active?: boolean;
}

/** Revenue and subscriptions, read-only: refunds and cancellations are done in Play Console. */
@UseGuards(AdminAuthGuard)
@Roles('owner', 'admin')
@Controller('admin/payments')
export class AdminPaymentsController {
  constructor(private readonly billing: AdminBillingService) {}

  @Get()
  summary() {
    return this.billing.summary();
  }

  @Get('subscriptions')
  subscriptions(@Query('state') state?: string) {
    return this.billing.listSubscriptions(state);
  }
}

@UseGuards(AdminAuthGuard)
@Controller('admin/experiments')
export class AdminExperimentsController {
  constructor(private readonly billing: AdminBillingService) {}

  @Get()
  @Roles('owner', 'admin', 'analyst')
  list() {
    return this.billing.listExperiments();
  }

  @Post()
  @Roles('owner', 'admin')
  create(@Body() body: ExperimentDto, @CurrentAdmin() admin: AdminUser) {
    return this.billing.createExperiment(body, admin);
  }

  @Patch(':key')
  @Roles('owner', 'admin')
  update(@Param('key') key: string, @Body() body: ExperimentDto, @CurrentAdmin() admin: AdminUser) {
    return this.billing.updateExperiment(key, body, admin);
  }
}
