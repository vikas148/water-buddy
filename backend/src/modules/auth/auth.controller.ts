import { Body, Controller, HttpCode, Post, UseGuards } from '@nestjs/common';
import { IsOptional, IsString, MaxLength } from 'class-validator';
import { CurrentUser } from '../../common/decorators/current-user.decorator';
import { AuthUser, FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { AuthService } from './auth.service';

export class SessionDto {
  /** IANA zone such as "Asia/Kolkata"; used for per-timezone day closing and campaigns. */
  @IsOptional()
  @IsString()
  @MaxLength(64)
  tz?: string;
}

@UseGuards(FirebaseAuthGuard)
@Controller('v1/auth')
export class AuthController {
  constructor(private readonly service: AuthService) {}

  /** The guard verifies the token and creates the user on first sight; this records device details. */
  @Post('session')
  @HttpCode(200)
  createSession(@CurrentUser() user: AuthUser, @Body() body: SessionDto) {
    return this.service.createSession(user, body);
  }
}
