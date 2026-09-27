import { Global, Injectable, Logger, Module } from '@nestjs/common';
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

/** Account actions on the Firebase side. Abstract so tests don't talk to Google. */
export abstract class AccountAdmin {
  /** Signs the user out everywhere: their current session ends within an hour, when its ID token expires. */
  abstract revokeSessions(uid: string): Promise<void>;
  abstract deleteAccount(uid: string): Promise<void>;
}

/**
 * Needs credentials with Firebase Auth admin rights: the attached service account on
 * Cloud Run, or GOOGLE_APPLICATION_CREDENTIALS locally.
 */
@Injectable()
export class FirebaseAccountAdmin extends AccountAdmin {
  private readonly log = new Logger(FirebaseAccountAdmin.name);
  private readonly app: App = getApps()[0] ?? initializeApp({ projectId: process.env.FIREBASE_PROJECT_ID });

  async revokeSessions(uid: string) {
    await getAuth(this.app).revokeRefreshTokens(uid);
  }

  async deleteAccount(uid: string) {
    try {
      await getAuth(this.app).deleteUser(uid);
    } catch (e) {
      // Already gone is fine: the goal is that the account doesn't exist.
      if ((e as { code?: string }).code !== 'auth/user-not-found') throw e;
      this.log.warn(`Firebase user ${uid} was already deleted`);
    }
  }
}

@Global()
@Module({
  providers: [
    { provide: TokenVerifier, useClass: FirebaseTokenVerifier },
    { provide: AccountAdmin, useClass: FirebaseAccountAdmin },
  ],
  exports: [TokenVerifier, AccountAdmin],
})
export class FirebaseModule {}
