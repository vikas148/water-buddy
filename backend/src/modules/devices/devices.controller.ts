import { Controller, Post, UseGuards } from '@nestjs/common';
import { FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { DevicesService } from './devices.service';

@UseGuards(FirebaseAuthGuard)
@Controller('v1/devices')
export class DevicesController {
  constructor(private readonly service: DevicesService) {}

  @Post()
  register() {
    return this.service.register();
  }
}
