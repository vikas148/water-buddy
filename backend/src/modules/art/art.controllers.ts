import {
  Body,
  Controller,
  Delete,
  Get,
  Headers,
  HttpCode,
  Param,
  Post,
  Req,
  Res,
  UploadedFile,
  UseGuards,
  UseInterceptors,
} from '@nestjs/common';
import { FileInterceptor } from '@nestjs/platform-express';
import { IsNumberString } from 'class-validator';
import type { Request, Response } from 'express';
import { CurrentAdmin } from '../../common/decorators/current-admin.decorator';
import { Roles } from '../../common/decorators/roles.decorator';
import { AdminAuthGuard, AdminUser } from '../../common/guards/admin-auth.guard';
import { ArtService } from './art.service';

class PublishDto {
  @IsNumberString()
  versionId: string;
}

/** Admin panel: upload, preview, publish and roll back artwork. */
@UseGuards(AdminAuthGuard)
@Roles('admin', 'content')
@Controller('admin/art')
export class AdminArtController {
  constructor(private readonly art: ArtService) {}

  @Get()
  list() {
    return this.art.listSlots();
  }

  @Post(':slot/versions')
  @UseInterceptors(FileInterceptor('file', { limits: { fileSize: 5 * 1024 * 1024, files: 1 } }))
  upload(@Param('slot') slot: string, @UploadedFile() file: Express.Multer.File | undefined, @CurrentAdmin() admin: AdminUser) {
    return this.art.upload(slot, file, admin);
  }

  @Post(':slot/publish')
  @HttpCode(200)
  publish(@Param('slot') slot: string, @Body() body: PublishDto, @CurrentAdmin() admin: AdminUser) {
    return this.art.publish(slot, body.versionId, admin);
  }

  @Delete(':slot/live')
  unpublish(@Param('slot') slot: string, @CurrentAdmin() admin: AdminUser) {
    return this.art.unpublish(slot, admin);
  }
}

/**
 * Public and cacheable (no sign-in needed), so it can sit behind a CDN later.
 * The app sends If-None-Match and gets 304 when nothing changed.
 */
@Controller('v1/art')
export class PublicArtController {
  constructor(private readonly art: ArtService) {}

  @Get('manifest')
  async manifest(@Headers('if-none-match') ifNoneMatch: string | undefined, @Res({ passthrough: true }) res: Response) {
    const manifest = await this.art.manifest();
    const etag = `"${manifest.version}"`;
    res.setHeader('ETag', etag);
    res.setHeader('Cache-Control', 'public, max-age=300');
    if (ifNoneMatch === etag) {
      res.status(304);
      return;
    }
    return manifest;
  }

  /** Files are content-addressed (the name is their SHA-256), so they never change. */
  @Get('files/*')
  async file(@Req() req: Request, @Res() res: Response) {
    const key = (req.params as Record<string, string>)['0'];
    const file = await this.art.file(key);
    res.setHeader('Content-Type', file.contentType);
    res.setHeader('Cache-Control', 'public, max-age=31536000, immutable');
    res.setHeader('ETag', `"${file.sha256}"`);
    file.stream.pipe(res);
  }
}
