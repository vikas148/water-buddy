import { GetObjectCommand, PutObjectCommand, S3Client } from '@aws-sdk/client-s3';
import { Global, Injectable, Module } from '@nestjs/common';
import { createReadStream } from 'node:fs';
import { mkdir, stat, writeFile } from 'node:fs/promises';
import { dirname, join, resolve } from 'node:path';
import { Readable } from 'node:stream';

/** Where uploaded files (pet art, pond layers) live. Keys are content-addressed and never overwritten. */
export abstract class ObjectStorage {
  abstract put(key: string, body: Buffer, contentType: string): Promise<void>;
  abstract get(key: string): Promise<Readable>;
}

/** Local disk, for development and tests. */
@Injectable()
export class LocalStorage extends ObjectStorage {
  private readonly root = resolve(process.env.LOCAL_STORAGE_DIR ?? '.storage');

  private path(key: string) {
    const p = resolve(join(this.root, key));
    if (!p.startsWith(this.root)) throw new Error('Invalid storage key');
    return p;
  }

  async put(key: string, body: Buffer): Promise<void> {
    const p = this.path(key);
    await mkdir(dirname(p), { recursive: true });
    await writeFile(p, body);
  }

  async get(key: string): Promise<Readable> {
    const p = this.path(key);
    await stat(p); // throws if missing
    return createReadStream(p);
  }
}

/**
 * Any S3-compatible bucket: Cloudflare R2, Google Cloud Storage (interoperability keys),
 * AWS S3 or MinIO. Configured with S3_* environment variables.
 */
@Injectable()
export class S3Storage extends ObjectStorage {
  private readonly bucket = requireEnv('S3_BUCKET');
  private readonly client = new S3Client({
    region: process.env.S3_REGION ?? 'auto',
    endpoint: process.env.S3_ENDPOINT || undefined,
    forcePathStyle: !!process.env.S3_ENDPOINT,
    // Only send checksums S3 itself needs: Google Cloud Storage and R2 reject the newer default ones.
    requestChecksumCalculation: 'WHEN_REQUIRED',
    responseChecksumValidation: 'WHEN_REQUIRED',
    credentials: process.env.S3_ACCESS_KEY_ID
      ? { accessKeyId: requireEnv('S3_ACCESS_KEY_ID'), secretAccessKey: requireEnv('S3_SECRET_ACCESS_KEY') }
      : undefined,
  });

  async put(key: string, body: Buffer, contentType: string): Promise<void> {
    await this.client.send(
      new PutObjectCommand({
        Bucket: this.bucket,
        Key: key,
        Body: body,
        ContentType: contentType,
        CacheControl: 'public, max-age=31536000, immutable',
      }),
    );
  }

  async get(key: string): Promise<Readable> {
    const out = await this.client.send(new GetObjectCommand({ Bucket: this.bucket, Key: key }));
    return out.Body as Readable;
  }
}

function requireEnv(name: string): string {
  const value = process.env[name];
  if (!value) throw new Error(`${name} must be set when STORAGE_DRIVER=s3`);
  return value;
}

@Global()
@Module({
  providers: [
    {
      provide: ObjectStorage,
      useFactory: () => (process.env.STORAGE_DRIVER === 's3' ? new S3Storage() : new LocalStorage()),
    },
  ],
  exports: [ObjectStorage],
})
export class StorageModule {}
