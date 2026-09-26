import { Controller, Post } from '@nestjs/common';
import { AuthService } from './auth.service';

@Controller('v1/auth')
export class AuthController {
  constructor(private readonly service: AuthService) {}

  @Post('session')
  createSession() {
    return this.service.createSession();
  }
}
