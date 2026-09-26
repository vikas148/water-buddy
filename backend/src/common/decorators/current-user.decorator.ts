import { createParamDecorator, ExecutionContext } from '@nestjs/common';
import { AuthUser } from '../guards/firebase-auth.guard';

/** The user attached by FirebaseAuthGuard. */
export const CurrentUser = createParamDecorator(
  (_: unknown, ctx: ExecutionContext): AuthUser => ctx.switchToHttp().getRequest().user,
);
