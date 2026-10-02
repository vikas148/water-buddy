import { BadRequestException, ConflictException, Inject, Injectable, NotFoundException } from '@nestjs/common';
import { Pool } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';
import { BASE_PETS } from '../pets/pets.service';

export interface PetInput {
  slug?: string;
  kind?: string;
  name?: string;
  youngName?: string | null;
  description?: string;
  rarity?: string;
  price?: number;
  premiumOnly?: boolean;
  active?: boolean;
  evolvesAtStreak?: number | null;
  sort?: number;
}

const RARITIES = ['common', 'rare', 'epic', 'legendary'];

/** The buddy catalog and the moderation queue. */
@Injectable()
export class AdminSocialService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly audit: AuditService,
  ) {}

  async listPets() {
    const { rows } = await this.db.query(
      `SELECT p.*, (SELECT count(*)::int FROM user_pets up WHERE up.pet_id = p.id) AS owners,
              (SELECT count(*)::int FROM users u WHERE u.active_pet = p.slug) AS active_users
       FROM pets p ORDER BY p.sort, p.id`,
    );
    return rows.map((p) => ({
      slug: p.slug,
      kind: p.kind,
      name: p.name,
      youngName: p.young_name,
      description: p.description,
      rarity: p.rarity,
      price: p.price_droplets,
      premiumOnly: p.premium_only,
      active: p.active,
      evolvesAtStreak: p.evolves_at_streak,
      sort: p.sort,
      owners: p.owners,
      activeUsers: p.active_users,
    }));
  }

  private validate(p: PetInput) {
    if (p.name !== undefined && (p.name.trim().length < 1 || p.name.length > 30)) throw new BadRequestException('Name: 1 to 30 characters');
    if (p.rarity !== undefined && !RARITIES.includes(p.rarity)) throw new BadRequestException(`Rarity: ${RARITIES.join(', ')}`);
    if (p.price !== undefined && (!Number.isInteger(p.price) || p.price < 0 || p.price > 100_000)) throw new BadRequestException('Price: 0 to 100000 Droplets');
    if (p.evolvesAtStreak != null && (!Number.isInteger(p.evolvesAtStreak) || p.evolvesAtStreak < 1 || p.evolvesAtStreak > 365)) {
      throw new BadRequestException('Evolves at: 1 to 365 days');
    }
  }

  async createPet(p: PetInput, admin: AdminUser) {
    if (!p.slug || !/^[a-z][a-z0-9_]{1,30}$/.test(p.slug)) throw new BadRequestException('Slug: lowercase letters, like froggy');
    if (!p.name) throw new BadRequestException('Give the buddy a name');
    this.validate(p);
    const { rows } = await this.db.query(
      `INSERT INTO pets (slug, kind, name, young_name, description, rarity, price_droplets, premium_only, active, evolves_at_streak, sort)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11) ON CONFLICT (slug) DO NOTHING RETURNING slug`,
      [p.slug, p.kind === 'decor' ? 'decor' : 'buddy', p.name.trim(), p.youngName ?? null, p.description ?? '', p.rarity ?? 'common', p.price ?? 0, p.premiumOnly ?? false, p.active ?? false, p.evolvesAtStreak ?? null, p.sort ?? 100],
    );
    if (!rows[0]) throw new ConflictException(`A buddy called ${p.slug} already exists`);
    await this.audit.record({ adminId: admin.id, action: 'pet.create', target: `pet:${p.slug}`, after: p });
    return (await this.listPets()).find((x) => x.slug === p.slug);
  }

  async updatePet(slug: string, p: PetInput, admin: AdminUser) {
    const before = (await this.listPets()).find((x) => x.slug === slug);
    if (!before) throw new NotFoundException('No such buddy');
    this.validate(p);
    if (BASE_PETS.includes(slug) && (p.active === false || (p.price ?? 0) > 0 || p.premiumOnly)) {
      throw new BadRequestException(`${before.name} is free for everyone, so it can't be priced, Premium-only or hidden`);
    }
    const next = {
      name: p.name?.trim() ?? before.name,
      youngName: p.youngName !== undefined ? p.youngName : before.youngName,
      description: p.description ?? before.description,
      rarity: p.rarity ?? before.rarity,
      price: p.price ?? before.price,
      premiumOnly: p.premiumOnly ?? before.premiumOnly,
      active: p.active ?? before.active,
      evolvesAtStreak: p.evolvesAtStreak !== undefined ? p.evolvesAtStreak : before.evolvesAtStreak,
      sort: p.sort ?? before.sort,
    };
    await this.db.query(
      `UPDATE pets SET name = $2, young_name = $3, description = $4, rarity = $5, price_droplets = $6, premium_only = $7,
         active = $8, evolves_at_streak = $9, sort = $10 WHERE slug = $1`,
      [slug, next.name, next.youngName, next.description, next.rarity, next.price, next.premiumOnly, next.active, next.evolvesAtStreak, next.sort],
    );
    await this.audit.record({ adminId: admin.id, action: 'pet.update', target: `pet:${slug}`, before, after: next });
    return (await this.listPets()).find((x) => x.slug === slug);
  }

  async listReports(status: string) {
    const { rows } = await this.db.query(
      `SELECT r.*, u.name AS reported_name, u.status AS reported_status, a.email AS resolved_by_email,
              (SELECT count(*)::int FROM reports o WHERE o.reported = r.reported) AS reports_against
       FROM reports r LEFT JOIN users u ON u.id = r.reported LEFT JOIN admin_users a ON a.id = r.resolved_by
       WHERE ($1 = 'all' OR r.status = $1)
       ORDER BY r.created_at DESC LIMIT 200`,
      [status],
    );
    return rows.map((r) => ({
      id: String(r.id),
      reason: r.reason,
      details: r.details,
      status: r.status,
      createdAt: r.created_at,
      reporter: r.reporter,
      reported: r.reported,
      // Names are what's reported, so moderators see them; they're chosen to be public to friends.
      reportedName: r.reported_name,
      reportedStatus: r.reported_status,
      reportsAgainst: r.reports_against,
      resolvedBy: r.resolved_by_email,
      resolvedAt: r.resolved_at,
      note: r.note,
    }));
  }

  async resolveReport(id: string, status: 'resolved' | 'dismissed', note: string | undefined, admin: AdminUser) {
    const { rows } = await this.db.query(
      `UPDATE reports SET status = $2, note = $3, resolved_by = $4, resolved_at = now() WHERE id = $1 RETURNING reported`,
      [id, status, note?.trim() || null, admin.id],
    );
    if (!rows[0]) throw new NotFoundException('No such report');
    await this.audit.record({ adminId: admin.id, action: `report.${status}`, target: `user:${rows[0].reported}`, reason: note });
    return { ok: true };
  }

  /** Clears a rude name (the user can pick a new one). */
  async clearName(userId: string, reason: string, admin: AdminUser) {
    const { rows } = await this.db.query('UPDATE users SET name = NULL WHERE id = $1 RETURNING id', [userId]);
    if (!rows[0]) throw new NotFoundException('No such user');
    await this.audit.record({ adminId: admin.id, action: 'user.clear-name', target: `user:${userId}`, reason });
    return { ok: true };
  }

  /** Droplets as compensation or a gift; shows in the user's wallet at once. */
  async grantDroplets(userId: string, amount: number, reason: string, admin: AdminUser) {
    if (!Number.isInteger(amount) || amount < 1 || amount > 5000) throw new BadRequestException('Amount: 1 to 5000 Droplets');
    const { rows } = await this.db.query('SELECT 1 FROM users WHERE id = $1', [userId]);
    if (!rows[0]) throw new NotFoundException('No such user');
    await this.db.query("INSERT INTO wallet_txns (user_id, delta, reason, ref) VALUES ($1, $2, 'grant', $3)", [userId, amount, admin.email]);
    await this.audit.record({ adminId: admin.id, action: 'user.grant-droplets', target: `user:${userId}`, reason, after: { amount } });
  }
}
