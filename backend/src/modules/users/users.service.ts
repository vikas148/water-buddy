import { BadRequestException, Inject, Injectable, Logger, NotFoundException } from '@nestjs/common';
import { Pool } from 'pg';
import { AccountAdmin } from '../../infra/firebase/token-verifier';
import { PG_POOL } from '../../infra/database/database.module';
import { checkName, cleanName } from '../../common/names';
import { resolveTimeZone } from '../../common/timezones';
import { isValidTimeZone } from '../auth/auth.service';
import { ProgressService } from '../logs/progress.service';

export interface Profile {
  id: string;
  name: string | null;
  tz: string;
  goalMl: number | null;
  wakeTime: string | null;
  sleepTime: string | null;
  weightKg: number | null;
  activity: string | null;
  overlayMode: string;
  sex: string | null;
  birthYear: number | null;
  heightCm: number | null;
  exerciseMinWeek: number | null;
  climate: string | null;
  /** Where the person lives (ISO 3166 code). Setting it marks it as their own pick. */
  country: string | null;
  /** True once the person picked [country] in the app; until then it's worked out from the phone. Read-only. */
  countryChosen: boolean;
  /** From the Google account; null for guests. Read-only. */
  email: string | null;
  /** The buddy picked during sign-up (POST /v1/pets/:slug/starter); null until then. Read-only. */
  starterPet: string | null;
  createdAt: string;
}

export type ProfilePatch = Partial<Omit<Profile, 'id' | 'createdAt' | 'email' | 'starterPet' | 'countryChosen'>>;

const COLUMNS: Record<keyof ProfilePatch, string> = {
  name: 'name',
  tz: 'tz',
  goalMl: 'goal_ml',
  wakeTime: 'wake_time',
  sleepTime: 'sleep_time',
  weightKg: 'weight_kg',
  activity: 'activity',
  overlayMode: 'overlay_mode',
  sex: 'sex',
  birthYear: 'birth_year',
  heightCm: 'height_cm',
  exerciseMinWeek: 'exercise_min_week',
  climate: 'climate',
  country: 'country',
};

/**
 * Tables holding a user's data, deleted with the account. Payment records
 * (subscriptions, billing_events, product_purchases, payments) are kept: Play and tax rules
 * require them, and they hold no profile data.
 */
const USER_TABLES = [
  'DELETE FROM drink_logs WHERE user_id = $1',
  'DELETE FROM daily_totals WHERE user_id = $1',
  'DELETE FROM streaks WHERE user_id = $1',
  'DELETE FROM wallet_txns WHERE user_id = $1',
  'DELETE FROM wallets WHERE user_id = $1',
  'DELETE FROM user_pets WHERE user_id = $1',
  'DELETE FROM friendships WHERE user_a = $1 OR user_b = $1',
  'DELETE FROM nudges WHERE from_user = $1 OR to_user = $1',
  'DELETE FROM promo_entitlements WHERE user_id = $1',
  'DELETE FROM notification_sends WHERE user_id = $1',
  'DELETE FROM reports WHERE reporter = $1 OR reported = $1',
  'DELETE FROM experiment_assignments WHERE user_id = $1',
  'DELETE FROM server_logs WHERE user_id = $1',
  'DELETE FROM users WHERE id = $1', // devices and support notes go with it (ON DELETE CASCADE)
];

@Injectable()
export class UsersService {
  private readonly log = new Logger(UsersService.name);

  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly accounts: AccountAdmin,
    private readonly progress: ProgressService,
  ) {}

  async getMe(userId: string): Promise<Profile> {
    const { rows } = await this.db.query(
      `SELECT id, name, tz, goal_ml, to_char(wake_time, 'HH24:MI') AS wake_time, to_char(sleep_time, 'HH24:MI') AS sleep_time,
              weight_kg, activity, overlay_mode, sex, birth_year, height_cm, exercise_min_week, climate, country, country_source,
              email, starter_pet, created_at
       FROM users WHERE id = $1`,
      [userId],
    );
    const r = rows[0];
    if (!r) throw new NotFoundException();
    return {
      id: r.id,
      name: r.name,
      tz: r.tz,
      goalMl: r.goal_ml,
      wakeTime: r.wake_time,
      sleepTime: r.sleep_time,
      weightKg: r.weight_kg === null ? null : Number(r.weight_kg),
      activity: r.activity,
      overlayMode: r.overlay_mode,
      sex: r.sex,
      birthYear: r.birth_year,
      heightCm: r.height_cm === null ? null : Number(r.height_cm),
      exerciseMinWeek: r.exercise_min_week,
      climate: r.climate,
      country: r.country,
      countryChosen: r.country_source === 'USER',
      email: r.email,
      starterPet: r.starter_pet,
      createdAt: r.created_at,
    };
  }

  async updateMe(userId: string, patch: ProfilePatch): Promise<Profile> {
    if (patch.tz !== undefined) {
      if (!patch.tz || !isValidTimeZone(patch.tz)) throw new BadRequestException('Unknown time zone');
      // Old names become current ones; a zone the database can't use is left out, not an error.
      const tz = await resolveTimeZone(this.db, patch.tz);
      if (tz) patch = { ...patch, tz };
      else {
        this.log.warn(`Ignoring time zone ${patch.tz} for ${userId}: unknown to the database`);
        const { tz: _dropped, ...rest } = patch;
        patch = rest;
      }
    }
    if (patch.birthYear != null) {
      const age = new Date().getUTCFullYear() - patch.birthYear;
      if (age < 5 || age > 120) throw new BadRequestException('Year of birth: someone aged 5 to 120');
    }
    if (typeof patch.name === 'string') {
      const problem = checkName(patch.name);
      if (problem) throw new BadRequestException(problem);
      patch = { ...patch, name: cleanName(patch.name) };
    }
    const entries = Object.entries(patch).filter(([k, v]) => v !== undefined && k in COLUMNS) as [keyof ProfilePatch, unknown][];
    if (entries.length) {
      const sets = entries.map(([k], i) => `${COLUMNS[k]} = $${i + 2}`).join(', ') + (patch.country ? ", country_source = 'USER'" : '');
      await this.db.query(`UPDATE users SET ${sets} WHERE id = $1`, [userId, ...entries.map(([, v]) => v)]);
      // A new goal or time zone changes whether today counts as met.
      if (patch.goalMl !== undefined || patch.tz !== undefined) await this.progress.refreshDays(userId, [new Date().toISOString()]);
    }
    return this.getMe(userId);
  }

  /** Deletes everything about the user, here and in Firebase (Play's account deletion rule). */
  async deleteAccount(userId: string): Promise<{ deleted: true }> {
    const client = await this.db.connect();
    let firebaseUid: string | undefined;
    try {
      await client.query('BEGIN');
      const { rows } = await client.query<{ firebase_uid: string }>('SELECT firebase_uid FROM users WHERE id = $1 FOR UPDATE', [userId]);
      if (!rows[0]) throw new NotFoundException('No such user');
      firebaseUid = rows[0].firebase_uid;
      for (const sql of USER_TABLES) await client.query(sql, [userId]);
      await client.query('COMMIT');
    } catch (e) {
      await client.query('ROLLBACK');
      throw e;
    } finally {
      client.release();
    }
    try {
      await this.accounts.deleteAccount(firebaseUid);
    } catch (e) {
      // The data is already gone; the empty sign-in account is harmless and can be retried.
      this.log.error(`Deleted data for ${userId} but not the Firebase account ${firebaseUid}: ${e}`);
    }
    return { deleted: true };
  }
}
