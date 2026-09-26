import { Controller, Get, Post, Param, UseGuards } from '@nestjs/common';
import { FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { PetsService } from './pets.service';

@UseGuards(FirebaseAuthGuard)
@Controller('v1/pets')
export class PetsController {
  constructor(private readonly service: PetsService) {}

  @Get()
  list() {
    return this.service.list();
  }

  @Post(':id/adopt')
  adopt(@Param('id') id: string) {
    return this.service.adopt(id);
  }
}
