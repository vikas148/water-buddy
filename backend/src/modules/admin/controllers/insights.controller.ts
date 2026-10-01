import { Body, Controller, Get, Header, Put, Query, UseGuards } from '@nestjs/common';
import { IsNumber, IsOptional, IsString, Length, MaxLength, MinLength } from 'class-validator';
import { CurrentAdmin } from '../../../common/decorators/current-admin.decorator';
import { Roles } from '../../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../../common/guards/admin-auth.guard';
import { AdminLogsService } from '../admin-logs.service';
import { AdminRevenueService } from '../admin-revenue.service';

class RateDto {
  @IsString()
  @Length(3, 3)
  currency: string;

  /** US dollars per unit of the currency; null removes the rate. */
  @IsOptional()
  @IsNumber()
  usdRate: number | null;

  @IsString()
  @MinLength(3)
  @MaxLength(300)
  reason: string;
}

/** Revenue and growth (MRR, ARR, churn, LTV, cohorts) from the payments ledger, plus CSV exports. */
@UseGuards(AdminAuthGuard)
@Controller('admin/revenue')
export class AdminRevenueController {
  constructor(private readonly revenue: AdminRevenueService) {}

  @Get()
  @Roles('owner', 'admin', 'analyst')
  report(@Query('months') months?: string) {
    return this.revenue.report(Number(months) || 24);
  }

  @Get('monthly.csv')
  @Roles('owner', 'admin', 'analyst')
  @Header('Content-Type', 'text/csv; charset=utf-8')
  monthly(@Query('months') months?: string) {
    return this.revenue.monthlyCsv(Number(months) || 24);
  }

  @Get('payments.csv')
  @Roles('owner', 'admin', 'analyst')
  @Header('Content-Type', 'text/csv; charset=utf-8')
  payments() {
    return this.revenue.paymentsCsv();
  }

  /** Exchange rates for the US dollar totals. */
  @Put('rates')
  @Roles('owner', 'admin')
  setRate(@Body() body: RateDto, @CurrentAdmin() admin: AdminUser) {
    return this.revenue.setRate(body.currency, body.usdRate ?? null, body.reason, admin);
  }
}

/** Server logs and API traffic, for support and for spotting problems after a release. */
@UseGuards(AdminAuthGuard)
@Roles('owner', 'admin', 'support')
@Controller('admin/logs')
export class AdminLogsController {
  constructor(private readonly logs: AdminLogsService) {}

  /** level=error,warn,info · q=text in route, message or source · userId · source · before=id */
  @Get()
  list(
    @Query('level') level?: string,
    @Query('q') q?: string,
    @Query('userId') userId?: string,
    @Query('source') source?: string,
    @Query('before') before?: string,
  ) {
    return this.logs.list({ level, q, userId, source, before });
  }

  @Get('summary')
  summary(@Query('hours') hours?: string) {
    return this.logs.summary(Number(hours) || 24);
  }
}
