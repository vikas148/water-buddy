import { Global, Injectable, Module } from '@nestjs/common';
import { App, getApps, initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';

export interface VerifiedToken {
  uid: string;
  email?: string;
  emailVerified?: boolean;
}

/** Abstract so tests can swap in a fake without talking to Google. */
export abstract class TokenVerifier {
  abstract verify(idToken: string): Promise<VerifiedToken>;
}

/**
 * Verifies Firebase ID tokens. Only the project ID is needed: firebase-admin checks the
 * signature against Google's public keys, so no service-account key is required for this.
 */
@Injectable()
export class FirebaseTokenVerifier extends TokenVerifier {
  private readonly app: App =
    getApps()[0] ?? initializeApp({ projectId: process.env.FIREBASE_PROJECT_ID });

  async verify(idToken: string): Promise<VerifiedToken> {
    const decoded = await getAuth(this.app).verifyIdToken(idToken);
    return { uid: decoded.uid, email: decoded.email, emailVerified: decoded.email_verified };
  }
}

@Global()
@Module({
  providers: [{ provide: TokenVerifier, useClass: FirebaseTokenVerifier }],
  exports: [TokenVerifier],
})
export class FirebaseModule {}
