import {
  CanActivate,
  ExecutionContext,
  ForbiddenException,
  Inject,
  Injectable,
  UnauthorizedException,
} from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';
import { TokenVerifier } from '../../infra/firebase/token-verifier';

export interface AuthUser {
  id: string;
  firebaseUid: string;
}

/**
 * Verifies the Firebase ID token on every request and attaches the app user.
 * The user row is created the first time a uid is seen, so endpoints never depend on
 * the client having called /v1/auth/session first (e.g. a sync that runs before it).
 */
@Injectable()
export class FirebaseAuthGuard implements CanActivate {
  constructor(
    private readonly verifier: TokenVerifier,
    @Inject(PG_POOL) private readonly db: Pool,
  ) {}

  async canActivate(ctx: ExecutionContext): Promise<boolean> {
    const req = ctx.switchToHttp().getRequest();
    const header: string | undefined = req.headers['authorization'];
    if (!header?.startsWith('Bearer ')) throw new UnauthorizedException();

    let uid: string;
    let email: string | null = null;
    try {
      const token = await this.verifier.verify(header.slice('Bearer '.length));
      uid = token.uid;
      // Guests have no email; a Google account's is only trusted once Google verified it.
      if (token.email && token.emailVerified) email = token.email.toLowerCase();
    } catch {
      throw new UnauthorizedException();
    }

    const user = (await this.findUser(uid)) ?? (await this.createUser(uid));
    // Signing up with Google (or linking a guest account to it) brings the email.
    if (email && user.email !== email) await this.db.query('UPDATE users SET email = $2 WHERE id = $1', [user.id, email]);
    // For the server logs (admin panel), also when the request is refused below.
    req.logUserId = user.id;
    req.debugUntil = user.debug_until ?? null;
    if (user.status !== 'active') throw new ForbiddenException(`Account is ${user.status}`);

    req.user = { id: user.id, firebaseUid: uid } satisfies AuthUser;
    return true;
  }

  private async findUser(uid: string) {
    const { rows } = await this.db.query<UserRow>('SELECT id, status, debug_until, email FROM users WHERE firebase_uid = $1', [uid]);
    return rows[0];
  }

  /** Only runs for a uid's first request; a concurrent first request may win the insert. */
  private async createUser(uid: string): Promise<UserRow> {
    const { rows } = await this.db.query<UserRow>(
      'INSERT INTO users (firebase_uid) VALUES ($1) ON CONFLICT (firebase_uid) DO NOTHING RETURNING id, status, debug_until, email',
      [uid],
    );
    return rows[0] ?? (await this.findUser(uid))!;
  }
}

interface UserRow {
  id: string;
  status: string;
  debug_until?: Date | null;
  email?: string | null;
}
