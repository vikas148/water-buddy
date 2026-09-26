import { SetMetadata } from '@nestjs/common';

export type AdminRole = 'owner' | 'admin' | 'support' | 'content' | 'analyst';
export const ROLES_KEY = 'roles';
export const Roles = (...roles: AdminRole[]) => SetMetadata(ROLES_KEY, roles);
