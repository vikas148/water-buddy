import { Module } from '@nestjs/common';
import { AdminArtController, PublicArtController } from './art.controllers';
import { ArtService } from './art.service';

/** Artwork uploaded in the admin panel and downloaded by the app. */
@Module({
  controllers: [AdminArtController, PublicArtController],
  providers: [ArtService],
})
export class ArtModule {}
