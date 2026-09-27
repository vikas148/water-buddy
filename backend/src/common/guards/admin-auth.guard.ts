import { CanActivate, ExecutionContext, ForbiddenException, Inject, Injectable, UnauthorizedException } from '@nestjs/common';
import { Reflector } from '@nestjs/core';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';
import { TokenVerifier } from '../../infra/firebase/token-verifier';
import { AdminRole, ROLES_KEY } from '../decorators/roles.decorator';

export interface AdminUser {
  id: string;
  email: string;
  role: AdminRole;
}

/**
 * Admin panel sign-in: a Firebase ID token (Google sign-in) whose verified email is listed in
 * admin_users. Roles are checked here on the server; the panel only hides what you can't use.
 * Owner always passes.
 */
@Injectable()
export class AdminAuthGuard implements CanActivate {
  constructor(
    private readonly reflector: Reflector,
    private readonly verifier: TokenVerifier,
    @Inject(PG_POOL) private readonly db: Pool,
  ) {}

  async canActivate(ctx: ExecutionContext): Promise<boolean> {
    const req = ctx.switchToHttp().getRequest();
    const header: string | undefined = req.headers['authorization'];
    if (!header?.startsWith('Bearer ')) throw new UnauthorizedException();

    let email: string | undefined;
    try {
      const token = await this.verifier.verify(header.slice('Bearer '.length));
      if (token.emailVerified) email = token.email;
    } catch {
      throw new UnauthorizedException();
    }
    if (!email) throw new ForbiddenException('Sign in with a verified Google account');

    const { rows } = await this.db.query<{ id: string; role: AdminRole }>(
      'SELECT id, role FROM admin_users WHERE lower(email) = lower($1) AND removed_at IS NULL',
      [email],
    );
    const admin = rows[0];
    if (!admin) throw new ForbiddenException(`${email} is not an admin`);

    const required = this.reflector.getAllAndOverride<AdminRole[] | undefined>(ROLES_KEY, [ctx.getHandler(), ctx.getClass()]);
    if (admin.role !== 'owner' && required && !required.includes(admin.role)) {
      throw new ForbiddenException(`The ${admin.role} role can't do this`);
    }
    req.admin = { id: admin.id, email, role: admin.role } satisfies AdminUser;
    return true;
  }
}
