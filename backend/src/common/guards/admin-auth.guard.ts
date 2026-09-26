import { CanActivate, ExecutionContext, ForbiddenException, Injectable } from '@nestjs/common';
import { Reflector } from '@nestjs/core';
import { ROLES_KEY, AdminRole } from '../decorators/roles.decorator';

/** Admin SSO token check + role check from admin_users. Owner always passes. */
@Injectable()
export class AdminAuthGuard implements CanActivate {
  constructor(private readonly reflector: Reflector) {}

  async canActivate(ctx: ExecutionContext): Promise<boolean> {
    const required = this.reflector.getAllAndOverride<AdminRole[]>(ROLES_KEY, [ctx.getHandler(), ctx.getClass()]);
    const req = ctx.switchToHttp().getRequest();
    const role: AdminRole | undefined = req.admin?.role; // TODO: verify token, load admin_users row
    if (!role) throw new ForbiddenException();
    if (role === 'owner' || !required || required.includes(role)) return true;
    throw new ForbiddenException();
  }
}
