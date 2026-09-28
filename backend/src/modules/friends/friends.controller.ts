import { Body, Controller, Delete, Get, HttpCode, Param, ParseUUIDPipe, Post, UseGuards } from '@nestjs/common';
import { IsBoolean, IsIn, IsOptional, IsString, MaxLength } from 'class-validator';
import { CurrentUser } from '../../common/decorators/current-user.decorator';
import { AuthUser, FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { FriendsService } from './friends.service';

class AddDto {
  @IsString()
  @MaxLength(20)
  code: string;
}

class ReportDto {
  @IsIn(['name', 'nudges', 'other'])
  reason: string;

  @IsOptional()
  @IsString()
  @MaxLength(500)
  details?: string;

  /** Also unfriend and block them. */
  @IsOptional()
  @IsBoolean()
  block?: boolean;
}

@UseGuards(FirebaseAuthGuard)
@Controller('v1/friends')
export class FriendsController {
  constructor(private readonly service: FriendsService) {}

  /** Friends with today's progress. */
  @Get()
  list(@CurrentUser() user: AuthUser) {
    return this.service.list(user.id);
  }

  /** My friend code and name, to share. */
  @Get('me')
  me(@CurrentUser() user: AuthUser) {
    return this.service.me(user.id);
  }

  @Post()
  add(@CurrentUser() user: AuthUser, @Body() body: AddDto) {
    return this.service.add(user.id, body.code);
  }

  @Delete(':id')
  remove(@CurrentUser() user: AuthUser, @Param('id', ParseUUIDPipe) id: string) {
    return this.service.remove(user.id, id);
  }

  @Post(':id/block')
  @HttpCode(200)
  block(@CurrentUser() user: AuthUser, @Param('id', ParseUUIDPipe) id: string) {
    return this.service.block(user.id, id);
  }

  @Post(':id/report')
  @HttpCode(200)
  report(@CurrentUser() user: AuthUser, @Param('id', ParseUUIDPipe) id: string, @Body() body: ReportDto) {
    return this.service.report(user.id, id, body.reason, body.details, body.block ?? false);
  }

  /** The pond you share with this friend: as full as the one furthest behind today. */
  @Get(':id/pond')
  pond(@CurrentUser() user: AuthUser, @Param('id', ParseUUIDPipe) id: string) {
    return this.service.sharedPond(user.id, id);
  }

  /** Rate-limited; 429 with retryAfterSeconds when too soon, 409 while they're asleep. */
  @Post(':id/nudge')
  @HttpCode(200)
  nudge(@CurrentUser() user: AuthUser, @Param('id', ParseUUIDPipe) id: string) {
    return this.service.nudge(user.id, id);
  }
}
