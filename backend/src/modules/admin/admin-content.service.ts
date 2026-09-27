import { BadRequestException, ConflictException, Inject, Injectable, NotFoundException } from '@nestjs/common';
import { Pool } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';
import { AppConfigService } from '../app-config/app-config.service';
import { validateConfigDoc } from '../app-config/config-doc';
import { FlagRules, validateRules } from '../app-config/flags';
import { isSassy, KINDS, MessageKind, moderate, MOODS } from '../app-config/messages';

export interface FlagInput {
  key?: string;
  description?: string;
  enabled?: boolean;
  rolloutPct?: number;
  rules?: unknown;
  reason: string;
}

export interface MessageInput {
  species?: string;
  mood?: string;
  locale?: string;
  kind?: string;
  text?: string;
  weight?: number;
  active?: boolean;
}

/** Throws a 400 with the validator's message, so the panel can show it as is. */
function check<T>(fn: () => T): T {
  try {
    return fn();
  } catch (e) {
    throw new BadRequestException(e instanceof Error ? e.message : String(e));
  }
}

/** Feature launches, message packs and app config: everything the app reads from /v1/config. */
@Injectable()
export class AdminContentService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly audit: AuditService,
    private readonly appConfig: AppConfigService,
  ) {}

  // --- Feature flags -------------------------------------------------------------------

  async listFlags() {
    const { rows } = await this.db.query(
      `SELECT f.key, f.description, f.enabled, f.rollout_pct, f.rules, f.updated_at, f.created_at, a.email AS updated_by
       FROM feature_flags f LEFT JOIN admin_users a ON a.id = f.updated_by ORDER BY f.key`,
    );
    return rows.map((r) => ({
      key: r.key,
      description: r.description,
      enabled: r.enabled,
      rolloutPct: r.rollout_pct,
      rules: r.rules as FlagRules,
      updatedAt: r.updated_at,
      updatedBy: r.updated_by,
      createdAt: r.created_at,
    }));
  }

  async createFlag(input: FlagInput, admin: AdminUser) {
    const key = input.key?.trim() ?? '';
    if (!/^[a-z][a-z0-9_]{1,48}$/.test(key)) throw new BadRequestException('Key: lowercase letters, numbers and _ (like shared_pond)');
    const rules = check(() => validateRules(input.rules));
    const { rows } = await this.db.query(
      `INSERT INTO feature_flags (key, description, enabled, rollout_pct, rules, updated_by, updated_at)
       VALUES ($1, $2, $3, $4, $5, $6, now()) ON CONFLICT (key) DO NOTHING RETURNING key`,
      [key, input.description ?? '', input.enabled ?? false, input.rolloutPct ?? 0, rules, admin.id],
    );
    if (!rows[0]) throw new ConflictException(`A flag called ${key} already exists`);
    const after = { enabled: input.enabled ?? false, rolloutPct: input.rolloutPct ?? 0, rules };
    await this.audit.record({ adminId: admin.id, action: 'flag.create', target: `flag:${key}`, reason: input.reason, after });
    this.appConfig.invalidate();
    return (await this.listFlags()).find((f) => f.key === key);
  }

  async updateFlag(key: string, input: FlagInput, admin: AdminUser) {
    const before = (await this.listFlags()).find((f) => f.key === key);
    if (!before) throw new NotFoundException(`No flag called ${key}`);
    const rules = input.rules === undefined ? before.rules : check(() => validateRules(input.rules));
    const next = {
      description: input.description ?? before.description,
      enabled: input.enabled ?? before.enabled,
      rolloutPct: input.rolloutPct ?? before.rolloutPct,
      rules,
    };
    await this.db.query(
      `UPDATE feature_flags SET description = $2, enabled = $3, rollout_pct = $4, rules = $5, updated_by = $6, updated_at = now()
       WHERE key = $1`,
      [key, next.description, next.enabled, next.rolloutPct, next.rules, admin.id],
    );
    const action = before.enabled && !next.enabled ? 'flag.kill' : 'flag.update';
    await this.audit.record({
      adminId: admin.id,
      action,
      target: `flag:${key}`,
      reason: input.reason,
      before: { enabled: before.enabled, rolloutPct: before.rolloutPct, rules: before.rules },
      after: { enabled: next.enabled, rolloutPct: next.rolloutPct, rules: next.rules },
    });
    this.appConfig.invalidate();
    return (await this.listFlags()).find((f) => f.key === key);
  }

  // --- Message packs -------------------------------------------------------------------

  async listMessages(filter: { species?: string; locale?: string; kind?: string }) {
    const { rows } = await this.db.query(
      `SELECT m.id, m.species, m.mood, m.locale, m.kind, m.text, m.weight, m.active, m.updated_at, a.email AS updated_by
       FROM message_packs m LEFT JOIN admin_users a ON a.id = m.updated_by
       WHERE ($1::text IS NULL OR m.species = $1) AND ($2::text IS NULL OR m.locale = $2) AND ($3::text IS NULL OR m.kind = $3)
       ORDER BY m.kind, m.mood, m.id`,
      [filter.species ?? null, filter.locale ?? null, filter.kind ?? null],
    );
    return rows.map((r) => ({
      id: String(r.id),
      species: r.species,
      mood: r.mood,
      locale: r.locale,
      kind: r.kind,
      text: r.text,
      weight: r.weight,
      active: r.active,
      updatedAt: r.updated_at,
      updatedBy: r.updated_by,
    }));
  }

  private validateMessage(m: Required<Pick<MessageInput, 'species' | 'mood' | 'locale' | 'kind' | 'text' | 'weight'>>) {
    if (!/^[a-z][a-z0-9_]{1,30}$/.test(m.species)) throw new BadRequestException('Species: lowercase letters, like olli');
    if (!/^[a-z]{2}$/.test(m.locale)) throw new BadRequestException('Language: a two-letter code like en or hi');
    if (!(KINDS as readonly string[]).includes(m.kind)) throw new BadRequestException(`Kind must be one of ${KINDS.join(', ')}`);
    if (isSassy(m.kind) ? m.mood !== 'ANY' : !(MOODS as readonly string[]).includes(m.mood)) {
      throw new BadRequestException(isSassy(m.kind) ? 'Sassy lines are for any mood (ANY)' : `Mood must be one of ${MOODS.join(', ')}`);
    }
    if (!Number.isInteger(m.weight) || m.weight < 0 || m.weight > 10) throw new BadRequestException('Weight is a whole number from 0 to 10');
    const problem = moderate(m.text, m.kind as MessageKind);
    if (problem) throw new BadRequestException(problem);
  }

  async createMessage(input: MessageInput, admin: AdminUser) {
    const kind = input.kind ?? 'reminder';
    const m = {
      species: input.species ?? 'olli',
      mood: isSassy(kind) ? 'ANY' : (input.mood ?? ''),
      locale: input.locale ?? 'en',
      kind,
      text: (input.text ?? '').trim(),
      weight: input.weight ?? 1,
    };
    this.validateMessage(m);
    const { rows } = await this.db.query(
      `INSERT INTO message_packs (species, mood, locale, kind, text, weight, active, updated_by)
       VALUES ($1, $2, $3, $4, $5, $6, true, $7) RETURNING id`,
      [m.species, m.mood, m.locale, m.kind, m.text, m.weight, admin.id],
    );
    await this.audit.record({ adminId: admin.id, action: 'message.create', target: `message:${rows[0].id}`, after: m });
    this.appConfig.invalidate();
    return { id: String(rows[0].id), ...m, active: true };
  }

  async updateMessage(id: string, input: MessageInput, admin: AdminUser) {
    const { rows } = await this.db.query('SELECT species, mood, locale, kind, text, weight, active FROM message_packs WHERE id = $1', [id]);
    const before = rows[0];
    if (!before) throw new NotFoundException('No such line');
    const next = {
      species: before.species,
      mood: input.mood ?? before.mood,
      locale: input.locale ?? before.locale,
      kind: before.kind,
      text: input.text !== undefined ? input.text.trim() : before.text,
      weight: input.weight ?? before.weight,
      active: input.active ?? before.active,
    };
    this.validateMessage(next);
    await this.db.query(
      'UPDATE message_packs SET mood = $2, locale = $3, text = $4, weight = $5, active = $6, updated_by = $7, updated_at = now() WHERE id = $1',
      [id, next.mood, next.locale, next.text, next.weight, next.active, admin.id],
    );
    await this.audit.record({ adminId: admin.id, action: 'message.update', target: `message:${id}`, before, after: next });
    this.appConfig.invalidate();
    return { id, ...next };
  }

  async deleteMessage(id: string, admin: AdminUser) {
    const { rows } = await this.db.query('DELETE FROM message_packs WHERE id = $1 RETURNING species, mood, locale, kind, text', [id]);
    if (!rows[0]) throw new NotFoundException('No such line');
    await this.audit.record({ adminId: admin.id, action: 'message.delete', target: `message:${id}`, before: rows[0] });
    this.appConfig.invalidate();
    return { deleted: true };
  }

  // --- App config ----------------------------------------------------------------------

  async getConfig() {
    const { rows } = await this.db.query(
      `SELECT v.id, v.doc, v.note, v.created_at, v.published_at, c.email AS created_by, p.email AS published_by
       FROM app_config_versions v
       LEFT JOIN admin_users c ON c.id = v.created_by LEFT JOIN admin_users p ON p.id = v.published_by
       ORDER BY v.id DESC LIMIT 30`,
    );
    const versions = rows.map((r) => ({
      id: String(r.id),
      doc: r.doc,
      note: r.note,
      createdAt: r.created_at,
      createdBy: r.created_by,
      publishedAt: r.published_at,
      publishedBy: r.published_by,
    }));
    const live = [...versions].filter((v) => v.publishedAt).sort((a, b) => +new Date(b.publishedAt) - +new Date(a.publishedAt) || +b.id - +a.id)[0] ?? null;
    return { liveId: live?.id ?? null, versions };
  }

  /** Saves a new version without publishing it (the guide: "changes staged then published"). */
  async saveConfig(doc: unknown, note: string | undefined, admin: AdminUser) {
    const clean = check(() => validateConfigDoc(doc));
    const { rows } = await this.db.query(
      'INSERT INTO app_config_versions (doc, note, created_by) VALUES ($1, $2, $3) RETURNING id',
      [clean, note?.trim() || null, admin.id],
    );
    await this.audit.record({ adminId: admin.id, action: 'config.save', target: `config:${rows[0].id}`, after: clean });
    return { id: String(rows[0].id), doc: clean };
  }

  /** Makes a version live; publishing an older one is a rollback. */
  async publishConfig(versionId: string, reason: string, admin: AdminUser) {
    const before = (await this.getConfig()).liveId;
    const { rows } = await this.db.query(
      'UPDATE app_config_versions SET published_at = now(), published_by = $2 WHERE id = $1 RETURNING id',
      [versionId, admin.id],
    );
    if (!rows[0]) throw new NotFoundException('No such config version');
    await this.audit.record({
      adminId: admin.id,
      action: 'config.publish',
      target: `config:${versionId}`,
      reason,
      before: { liveId: before },
      after: { liveId: versionId },
    });
    this.appConfig.invalidate();
    return this.getConfig();
  }
}
