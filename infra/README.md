# Infra

Region: `asia-south1` (Mumbai). Add a second region only when latency data calls for it.

| Service | Runs on | Image / source |
|---------|---------|----------------|
| API | Cloud Run, min 1 instance | `backend/Dockerfile` (`node dist/main.js`) |
| Workers | Cloud Run (separate service) | same image, `node dist/worker.js` |
| Admin panel | Cloud Run or Vercel, `admin.yourapp.com` | `admin/` |
| PostgreSQL | Cloud SQL / Neon / Supabase | `backend/db/migrations` |
| Redis | Upstash / Memorystore | |
| Assets (Rive, pet art, message packs) | Cloudflare R2 or GCS + CDN | |
| Push, Remote Config, Crashlytics, Analytics | Firebase | |

Secrets live in Secret Manager, never in the repo. Use least-privilege service accounts.

TODO: Terraform or `gcloud` deploy scripts once the first environment exists.
