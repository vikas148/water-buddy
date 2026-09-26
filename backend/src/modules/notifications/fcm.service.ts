import { Injectable } from '@nestjs/common';

@Injectable()
export class FcmService {
  /** Sends data messages in batches of up to 500 tokens; removes tokens that return UNREGISTERED. */
  async sendToTokens(tokens: string[], data: Record<string, string>) {
    // TODO: firebase-admin messaging().sendEachForMulticast
  }
}
