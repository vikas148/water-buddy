import { createParamDecorator, ExecutionContext } from '@nestjs/common';
import { AdminUser } from '../guards/admin-auth.guard';

/** The admin attached by AdminAuthGuard. */
export const CurrentAdmin = createParamDecorator(
  (_: unknown, ctx: ExecutionContext): AdminUser => ctx.switchToHttp().getRequest().admin,
);
