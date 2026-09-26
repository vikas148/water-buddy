import { BadRequestException, Inject, Injectable, NotFoundException } from '@nestjs/common';
import { createHash } from 'node:crypto';
import { Readable } from 'node:stream';
import { Pool } from 'pg';
import { AuditService } from '../../common/audit/audit.service';
import { AdminUser } from '../../common/guards/admin-auth.guard';
import { PG_POOL } from '../../infra/database/database.module';
import { ObjectStorage } from '../../infra/storage/object-storage';
import { ART_SLOTS, ArtSlot, CONTENT_TYPES, SLOTS_BY_KEY, sniff } from './art-slots';

export interface ArtVersion {
  id: string;
  slot: string;
  url: string;
  sha256: string;
  contentType: string;
  sizeBytes: number;
  width: number | null;
  height: number | null;
  originalName: string | null;
  uploadedBy: string | null;
  createdAt: string;
}

export interface ManifestAsset {
  url: string;
  sha256: string;
  size: number;
  contentType: string;
  width: number | null;
  height: number | null;
}

export interface Manifest {
  /** Changes whenever anything is published or unpublished. */
  version: string;
  assets: Record<string, ManifestAsset>;
}

const KEY_PATTERN = /^art\/[a-z0-9.]+\/[0-9a-f]{64}\.(png|webp|riv)$/;

@Injectable()
export class ArtService {
  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly storage: ObjectStorage,
    private readonly audit: AuditService,
  ) {}

  /** Files are served by the API unless a CDN base URL is configured. */
  private url(key: string) {
    const base = process.env.ASSET_PUBLIC_BASE_URL?.replace(/\/$/, '');
    return base ? `${base}/${key}` : `/v1/art/files/${key}`;
  }

  private slot(key: string): ArtSlot {
    const slot = SLOTS_BY_KEY.get(key);
    if (!slot) throw new NotFoundException(`Unknown art slot "${key}"`);
    return slot;
  }

  async listSlots() {
    const { rows: versions } = await this.db.query(
      `SELECT v.*, a.email AS uploaded_by_email
       FROM art_versions v LEFT JOIN admin_users a ON a.id = v.uploaded_by
       ORDER BY v.created_at DESC`,
    );
    const { rows: live } = await this.db.query('SELECT slot, version_id, published_at FROM art_live');
    const liveBySlot = new Map(live.map((l) => [l.slot, l]));
    return ART_SLOTS.map((slot) => {
      const mine = versions.filter((v) => v.slot === slot.key).slice(0, 20).map((v) => this.toVersion(v));
      const l = liveBySlot.get(slot.key);
      return { ...slot, liveVersionId: l ? String(l.version_id) : null, publishedAt: l?.published_at ?? null, versions: mine };
    });
  }

  /** Stores a new version (or returns the existing one if the same file was uploaded before). */
  async upload(slotKey: string, file: { buffer: Buffer; originalname?: string } | undefined, admin: AdminUser): Promise<ArtVersion> {
    const slot = this.slot(slotKey);
    if (!file?.buffer?.length) throw new BadRequestException('No file uploaded');
    if (file.buffer.length > slot.maxBytes) {
      throw new BadRequestException(`File is ${Math.round(file.buffer.length / 1024)} KB; the limit for this slot is ${slot.maxBytes / 1024} KB`);
    }
    const sniffed = sniff(file.buffer);
    if (!sniffed || !slot.kinds.includes(sniffed.kind)) {
      throw new BadRequestException(`This slot takes ${slot.kinds.join(' or ').toUpperCase()} files`);
    }
    const sha256 = createHash('sha256').update(file.buffer).digest('hex');
    const key = `art/${slot.key}/${sha256}.${sniffed.kind}`;
    const contentType = CONTENT_TYPES[sniffed.kind];

    const existing = await this.db.query('SELECT * FROM art_versions WHERE slot = $1 AND sha256 = $2', [slot.key, sha256]);
    if (existing.rows[0]) return this.toVersion(existing.rows[0]);

    await this.storage.put(key, file.buffer, contentType);
    const { rows } = await this.db.query(
      `INSERT INTO art_versions (slot, storage_key, sha256, content_type, size_bytes, width, height, original_name, uploaded_by)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9) RETURNING *`,
      [slot.key, key, sha256, contentType, file.buffer.length, sniffed.width ?? null, sniffed.height ?? null, file.originalname ?? null, admin.id],
    );
    await this.audit.record({ adminId: admin.id, action: 'art.upload', target: slot.key, after: { versionId: rows[0].id, sha256 } });
    return this.toVersion(rows[0]);
  }

  async publish(slotKey: string, versionId: string, admin: AdminUser) {
    const slot = this.slot(slotKey);
    const { rows } = await this.db.query('SELECT id FROM art_versions WHERE id = $1 AND slot = $2', [versionId, slot.key]);
    if (!rows[0]) throw new NotFoundException('That version does not belong to this slot');
    const before = await this.db.query('SELECT version_id FROM art_live WHERE slot = $1', [slot.key]);
    await this.db.query(
      `INSERT INTO art_live (slot, version_id, published_by, published_at) VALUES ($1, $2, $3, now())
       ON CONFLICT (slot) DO UPDATE SET version_id = EXCLUDED.version_id, published_by = EXCLUDED.published_by, published_at = now()`,
      [slot.key, versionId, admin.id],
    );
    await this.audit.record({
      adminId: admin.id,
      action: 'art.publish',
      target: slot.key,
      before: before.rows[0] ? { versionId: String(before.rows[0].version_id) } : null,
      after: { versionId },
    });
    return { slot: slot.key, liveVersionId: versionId };
  }

  /** The app goes back to its built-in art for this slot. */
  async unpublish(slotKey: string, admin: AdminUser) {
    const slot = this.slot(slotKey);
    const { rows } = await this.db.query('DELETE FROM art_live WHERE slot = $1 RETURNING version_id', [slot.key]);
    if (rows[0]) {
      await this.audit.record({ adminId: admin.id, action: 'art.unpublish', target: slot.key, before: { versionId: String(rows[0].version_id) } });
    }
    return { slot: slot.key, liveVersionId: null };
  }

  async manifest(): Promise<Manifest> {
    const { rows } = await this.db.query(
      `SELECT l.slot, v.storage_key, v.sha256, v.size_bytes, v.content_type, v.width, v.height
       FROM art_live l JOIN art_versions v ON v.id = l.version_id
       ORDER BY l.slot`,
    );
    const assets: Record<string, ManifestAsset> = {};
    for (const r of rows) {
      assets[r.slot] = { url: this.url(r.storage_key), sha256: r.sha256, size: r.size_bytes, contentType: r.content_type, width: r.width, height: r.height };
    }
    const version = createHash('sha256').update(JSON.stringify(assets)).digest('hex').slice(0, 16);
    return { version, assets };
  }

  /** Only files that were uploaded through this service can be read. */
  async file(key: string): Promise<{ stream: Readable; contentType: string; sha256: string }> {
    if (!KEY_PATTERN.test(key)) throw new NotFoundException();
    const { rows } = await this.db.query('SELECT content_type, sha256 FROM art_versions WHERE storage_key = $1', [key]);
    if (!rows[0]) throw new NotFoundException();
    return { stream: await this.storage.get(key), contentType: rows[0].content_type, sha256: rows[0].sha256 };
  }

  private toVersion(r: Record<string, any>): ArtVersion {
    return {
      id: String(r.id),
      slot: r.slot,
      url: this.url(r.storage_key),
      sha256: r.sha256,
      contentType: r.content_type,
      sizeBytes: r.size_bytes,
      width: r.width,
      height: r.height,
      originalName: r.original_name,
      uploadedBy: r.uploaded_by_email ?? null,
      createdAt: new Date(r.created_at).toISOString(),
    };
  }
}
