import { BadRequestException, ConflictException, Inject, Injectable, NotFoundException } from '@nestjs/common';
import { Pool } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminRole } from '../../common/decorators/roles.decorator';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';

export const ROLES: AdminRole[] = ['owner', 'admin', 'support', 'content', 'analyst'];

/** Who can use the panel. Only owners get here (enforced by the controller). */
@Injectable()
export class AdminsService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly audit: AuditService,
  ) {}

  async list() {
    const { rows } = await this.db.query(
      `SELECT a.id, a.email, a.role, (SELECT max(at) FROM audit_log l WHERE l.admin_id = a.id) AS last_action_at
       FROM admin_users a WHERE a.removed_at IS NULL ORDER BY a.role = 'owner' DESC, a.email`,
    );
    return rows.map((r) => ({ id: r.id, email: r.email, role: r.role, lastActionAt: r.last_action_at }));
  }

  async add(email: string, role: AdminRole, admin: AdminUser) {
    const clean = email.trim().toLowerCase();
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(clean)) throw new BadRequestException('Enter an email address');
    // Someone removed earlier comes back with the new role.
    const { rows } = await this.db.query(
      `INSERT INTO admin_users (email, role) VALUES ($1, $2)
       ON CONFLICT (email) DO UPDATE SET role = EXCLUDED.role, removed_at = NULL WHERE admin_users.removed_at IS NOT NULL
       RETURNING id`,
      [clean, role],
    );
    if (!rows[0]) throw new ConflictException(`${clean} is already an admin`);
    await this.audit.record({ adminId: admin.id, action: 'admin.add', target: `admin:${clean}`, after: { role } });
    return this.list();
  }

  private async ownerCount() {
    const { rows } = await this.db.query("SELECT count(*)::int AS n FROM admin_users WHERE role = 'owner' AND removed_at IS NULL");
    return rows[0].n as number;
  }

  private async find(id: string) {
    const { rows } = await this.db.query('SELECT id, email, role FROM admin_users WHERE id::text = $1 AND removed_at IS NULL', [id]);
    if (!rows[0]) throw new NotFoundException('No such admin');
    return rows[0] as { id: string; email: string; role: AdminRole };
  }

  async changeRole(id: string, role: AdminRole, admin: AdminUser) {
    const target = await this.find(id);
    if (target.role === 'owner' && role !== 'owner' && (await this.ownerCount()) === 1) {
      throw new BadRequestException('There must always be at least one owner');
    }
    await this.db.query('UPDATE admin_users SET role = $2 WHERE id = $1', [target.id, role]);
    await this.audit.record({ adminId: admin.id, action: 'admin.role', target: `admin:${target.email}`, before: { role: target.role }, after: { role } });
    return this.list();
  }

  async remove(id: string, admin: AdminUser) {
    const target = await this.find(id);
    if (target.id === admin.id) throw new BadRequestException("You can't remove yourself");
    if (target.role === 'owner' && (await this.ownerCount()) === 1) throw new BadRequestException('There must always be at least one owner');
    await this.db.query('UPDATE admin_users SET removed_at = now() WHERE id = $1', [target.id]);
    await this.audit.record({ adminId: admin.id, action: 'admin.remove', target: `admin:${target.email}`, before: { role: target.role } });
    return this.list();
  }

  /** Newest first; pass the last id you got as `before` for the next page. */
  async auditLog(filter: { action?: string; target?: string; before?: string }) {
    const { rows } = await this.db.query(
      `SELECT l.id, l.action, l.target, l.reason, l.before, l.after, l.at, a.email AS admin
       FROM audit_log l LEFT JOIN admin_users a ON a.id = l.admin_id
       WHERE ($1::text IS NULL OR l.action LIKE $1 || '%')
         AND ($2::text IS NULL OR l.target = $2)
         AND ($3::bigint IS NULL OR l.id < $3)
       ORDER BY l.id DESC LIMIT 100`,
      [filter.action || null, filter.target || null, filter.before && /^\d+$/.test(filter.before) ? filter.before : null],
    );
    return rows.map((r) => ({ ...r, id: String(r.id) }));
  }
}
