import { Controller, Delete, Get, Patch, UseGuards } from '@nestjs/common';
import { FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { UsersService } from './users.service';

@UseGuards(FirebaseAuthGuard)
@Controller('v1/me')
export class UsersController {
  constructor(private readonly service: UsersService) {}

  @Get()
  getMe() {
    return this.service.getMe();
  }

  @Patch()
  updateMe() {
    return this.service.updateMe();
  }

  @Delete()
  deleteMe() {
    return this.service.deleteMe();
  }
}
