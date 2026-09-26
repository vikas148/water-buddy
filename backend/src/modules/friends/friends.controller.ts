import { Controller, Post, Param, UseGuards } from '@nestjs/common';
import { FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { FriendsService } from './friends.service';

@UseGuards(FirebaseAuthGuard)
@Controller('v1/friends')
export class FriendsController {
  constructor(private readonly service: FriendsService) {}

  @Post('invite')
  invite() {
    return this.service.invite();
  }

  @Post('accept')
  accept() {
    return this.service.accept();
  }

  @Post(':id/nudge')
  nudge(@Param('id') id: string) {
    return this.service.nudge(id);
  }
}
