import { Controller, Post, UseGuards } from '@nestjs/common';
import { FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { BillingService } from './billing.service';

@UseGuards(FirebaseAuthGuard)
@Controller('v1/billing')
export class BillingController {
  constructor(private readonly service: BillingService) {}

  @Post('verify')
  verify() {
    return this.service.verify();
  }
}
