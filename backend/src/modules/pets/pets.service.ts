import { BadRequestException, ConflictException, ForbiddenException, Inject, Injectable, NotFoundException } from '@nestjs/common';
import { Pool } from 'pg';
import { PG_POOL } from '../../infra/database/database.module';
import { BillingService } from '../billing/billing.service';
import { DROPLETS, ProgressService } from '../logs/progress.service';

/** Koi (the mascot) is where everyone starts. */
export const STARTER_PET = 'koi';
/** Buddies everyone has, for free: Koi and Olli. Sign-up can also pick one other first buddy (pets.starter). */
export const BASE_PETS = ['koi', 'olli'];

/**
 * The collection: buddies and pond decorations, what you own, spending Droplets (the server
 * checks the balance). Decorations are switched on and off; one buddy lives in the pond.
 */
@Injectable()
export class PetsService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly progress: ProgressService,
    private readonly billing: BillingService,
  ) {}

  async list(userId: string) {
    const [pets, owned, user, balance, streaks] = await Promise.all([
      this.db.query('SELECT * FROM pets WHERE active ORDER BY sort, id'),
      this.db.query('SELECT p.slug, up.is_active FROM user_pets up JOIN pets p ON p.id = up.pet_id WHERE up.user_id = $1', [userId]),
      this.db.query('SELECT active_pet, starter_pet FROM users WHERE id = $1', [userId]),
      this.progress.balance(userId),
      this.progress.streaks(userId),
    ]);
    const mine = new Set([...BASE_PETS, ...owned.rows.map((r) => r.slug)]);
    const placed = new Set(owned.rows.filter((r) => r.is_active).map((r) => r.slug));
    return {
      droplets: balance,
      rules: DROPLETS,
      streak: streaks,
      active: user.rows[0]?.active_pet ?? STARTER_PET,
      /** The first buddy picked at sign-up; null while it can still be picked. */
      starterPet: user.rows[0]?.starter_pet ?? null,
      /** Decorations switched on in the pond. */
      decor: pets.rows.filter((p) => p.kind === 'decor' && placed.has(p.slug)).map((p) => p.slug),
      pets: pets.rows.map((p) => ({
        slug: p.slug,
        kind: p.kind,
        name: p.name,
        youngName: p.young_name,
        description: p.description,
        rarity: p.rarity,
        price: p.price_droplets,
        premiumOnly: p.premium_only,
        evolvesAtStreak: p.evolves_at_streak,
        starter: p.starter,
        owned: mine.has(p.slug),
        placed: placed.has(p.slug),
      })),
    };
  }

  /**
   * Spends Droplets on a buddy. The per-user lock makes two taps (or two phones) at once
   * unable to spend the same Droplets twice.
   */
  async adopt(userId: string, slug: string) {
    const client = await this.db.connect();
    try {
      await client.query('BEGIN');
      await client.query('SELECT pg_advisory_xact_lock(hashtext($1))', [`wallet:${userId}`]);
      const { rows } = await client.query('SELECT id, name, kind, price_droplets, premium_only FROM pets WHERE slug = $1 AND active', [slug]);
      const pet = rows[0];
      if (!pet) throw new NotFoundException('No such buddy');
      if (pet.premium_only && !(await this.billing.entitlement(userId)).premium) throw new ForbiddenException('This buddy comes with Premium');
      const has = await client.query('SELECT 1 FROM user_pets WHERE user_id = $1 AND pet_id = $2', [userId, pet.id]);
      if (has.rows[0] || BASE_PETS.includes(slug)) throw new ConflictException(`${pet.name} is already yours`);
      const balance = await this.progress.balance(userId, client);
      if (balance < pet.price_droplets) {
        throw new BadRequestException(`You need ${pet.price_droplets - balance} more Droplets for ${pet.name}. Keep drinking!`);
      }
      await client.query('INSERT INTO wallet_txns (user_id, delta, reason, ref) VALUES ($1, $2, $3, $4)', [userId, -pet.price_droplets, 'adopt', slug]);
      // A new decoration goes straight into the pond.
      await client.query('INSERT INTO user_pets (user_id, pet_id, is_active) VALUES ($1, $2, $3)', [userId, pet.id, pet.kind === 'decor']);
      await client.query('COMMIT');
    } catch (e) {
      await client.query('ROLLBACK');
      throw e;
    } finally {
      client.release();
    }
    return this.list(userId);
  }

  /**
   * Sign-up's "pick your buddy": one of the starter buddies, free, once per account. Picking the same
   * one again is fine (the app retries after a lost connection).
   */
  async pickStarter(userId: string, slug: string) {
    const client = await this.db.connect();
    try {
      await client.query('BEGIN');
      const { rows: pets } = await client.query("SELECT id, name, starter FROM pets WHERE slug = $1 AND active AND kind = 'buddy'", [slug]);
      const pet = pets[0];
      if (!pet) throw new NotFoundException('No such buddy');
      if (!pet.starter) throw new BadRequestException(`${pet.name} isn't one of the first buddies; adopt it with Droplets`);
      const { rows: users } = await client.query('SELECT starter_pet FROM users WHERE id = $1 FOR UPDATE', [userId]);
      const picked = users[0]?.starter_pet;
      if (picked && picked !== slug) throw new ConflictException('You already picked your first buddy');
      if (!BASE_PETS.includes(slug)) {
        await client.query('INSERT INTO user_pets (user_id, pet_id) VALUES ($1, $2) ON CONFLICT DO NOTHING', [userId, pet.id]);
      }
      await client.query('UPDATE users SET starter_pet = $2, active_pet = $2 WHERE id = $1', [userId, slug]);
      await client.query('COMMIT');
    } catch (e) {
      await client.query('ROLLBACK');
      throw e;
    } finally {
      client.release();
    }
    return this.list(userId);
  }

  /** Makes an owned buddy the one living in the pond (and peeking, and visiting friends). */
  async activate(userId: string, slug: string) {
    if (!BASE_PETS.includes(slug)) {
      const { rows } = await this.db.query(
        "SELECT 1 FROM user_pets up JOIN pets p ON p.id = up.pet_id WHERE up.user_id = $1 AND p.slug = $2 AND p.kind = 'buddy'",
        [userId, slug],
      );
      if (!rows[0]) throw new ForbiddenException("That buddy isn't yours yet");
    }
    await this.db.query('UPDATE users SET active_pet = $2 WHERE id = $1', [userId, slug]);
    return this.list(userId);
  }

  /** Shows or hides an owned decoration in the pond. */
  async place(userId: string, slug: string, on: boolean) {
    const { rowCount } = await this.db.query(
      `UPDATE user_pets up SET is_active = $3 FROM pets p
       WHERE p.id = up.pet_id AND up.user_id = $1 AND p.slug = $2 AND p.kind = 'decor'`,
      [userId, slug, on],
    );
    if (!rowCount) throw new ForbiddenException("That decoration isn't yours yet");
    return this.list(userId);
  }
}
