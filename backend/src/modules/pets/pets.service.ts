import { Injectable } from '@nestjs/common';

/** Catalog, owned pets, spend Droplets (server validates balances). */
@Injectable()
export class PetsService {
  async list() {
    // TODO
    return {};
  }

  async adopt(id: string) {
    // TODO
    return {};
  }
}
