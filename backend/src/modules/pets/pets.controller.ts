import { Controller, Get, HttpCode, Param, Post, UseGuards } from '@nestjs/common';
import { CurrentUser } from '../../common/decorators/current-user.decorator';
import { AuthUser, FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { PetsService } from './pets.service';

@UseGuards(FirebaseAuthGuard)
@Controller('v1/pets')
export class PetsController {
  constructor(private readonly service: PetsService) {}

  /** Catalog, what I own, my Droplets and streak. */
  @Get()
  list(@CurrentUser() user: AuthUser) {
    return this.service.list(user.id);
  }

  @Post(':slug/adopt')
  @HttpCode(200)
  adopt(@CurrentUser() user: AuthUser, @Param('slug') slug: string) {
    return this.service.adopt(user.id, slug);
  }

  @Post(':slug/activate')
  @HttpCode(200)
  activate(@CurrentUser() user: AuthUser, @Param('slug') slug: string) {
    return this.service.activate(user.id, slug);
  }
}
