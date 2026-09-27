import { Body, Controller, HttpCode, Post, UseGuards } from '@nestjs/common';
import { IsOptional, IsString, MaxLength, MinLength } from 'class-validator';
import { CurrentUser } from '../../common/decorators/current-user.decorator';
import { AuthUser, FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { DevicesService } from './devices.service';

class DeviceDto {
  @IsString()
  @MinLength(20)
  @MaxLength(4096)
  token: string;

  @IsOptional() @IsString() @MaxLength(40) appVersion?: string;
  @IsOptional() @IsString() @MaxLength(40) osVersion?: string;
}

@UseGuards(FirebaseAuthGuard)
@Controller('v1/devices')
export class DevicesController {
  constructor(private readonly service: DevicesService) {}

  /** Register or refresh this phone's FCM token (for nudges from friends). */
  @Post()
  @HttpCode(200)
  register(@CurrentUser() user: AuthUser, @Body() body: DeviceDto) {
    return this.service.register(user.id, body.token, body.appVersion, body.osVersion);
  }
}
