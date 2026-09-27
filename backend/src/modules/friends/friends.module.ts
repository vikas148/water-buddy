import { Module } from '@nestjs/common';
import { LogsModule } from '../logs/logs.module';
import { FriendsController } from './friends.controller';
import { FriendsService } from './friends.service';
import { InviteController } from './invite.controller';

@Module({
  imports: [LogsModule],
  controllers: [FriendsController, InviteController],
  providers: [FriendsService],
  exports: [FriendsService],
})
export class FriendsModule {}
