import { Injectable } from '@nestjs/common';

/** Feature flags, experiments, message packs, pet catalog version. Later served as versioned JSON on the CDN. */
@Injectable()
export class AppConfigService {
  async getConfig() {
    // TODO
    return {};
  }
}
