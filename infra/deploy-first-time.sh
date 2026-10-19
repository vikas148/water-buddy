#!/usr/bin/env bash
# First deployment to Google Cloud from your PC, and the GitHub settings that let every push to main
# deploy after that. Safe to run again: everything it creates is skipped if it already exists.
#
# Needs: gcloud (signed in as a project owner: `gcloud auth login`), docker, gh (signed in), node, and
# cloud-sql-proxy on the PATH (https://cloud.google.com/sql/docs/postgres/sql-proxy#install).
# Billing must be on for the project (Firebase "Blaze" plan).
#
#   PROJECT=water-buddy-99490 bash infra/deploy-first-time.sh
#
# Optional: REGION (default asia-south1, Mumbai), GITHUB_REPO (default: this repo).
set -euo pipefail

PROJECT=${PROJECT:?set PROJECT to the Google Cloud project id}
REGION=${REGION:-asia-south1}
GCLOUD=${GCLOUD:-gcloud}
# On Windows, a gcloud path with spaces ("Cloud SDK") breaks any argument that has spaces too; use the short name.
if [[ "$GCLOUD" == *" "* ]] && command -v cygpath >/dev/null; then GCLOUD=$(cygpath -u "$(cygpath -d "$GCLOUD")"); fi
ROOT=$(cd "$(dirname "$0")/.." && pwd)
API_SA="water-buddy-api@$PROJECT.iam.gserviceaccount.com"
DEPLOY_SA="github-deploy@$PROJECT.iam.gserviceaccount.com"
BUCKET="$PROJECT-art"
INSTANCE=water-buddy-db
CONN="$PROJECT:$REGION:$INSTANCE"
REPO="$REGION-docker.pkg.dev/$PROJECT/water-buddy"
TAG=$(git -C "$ROOT" rev-parse --short=12 HEAD)
g() { "$GCLOUD" --project "$PROJECT" --quiet "$@"; }
say() { printf '\n== %s\n' "$*"; }
random() { node -e "console.log(require('crypto').randomBytes(24).toString('base64url'))"; }

say "Turning on the Google Cloud services"
g services enable run.googleapis.com artifactregistry.googleapis.com secretmanager.googleapis.com \
  cloudscheduler.googleapis.com iam.googleapis.com storage.googleapis.com fcm.googleapis.com \
  identitytoolkit.googleapis.com androidpublisher.googleapis.com pubsub.googleapis.com sqladmin.googleapis.com

say "Image registry"
g artifacts repositories describe water-buddy --location "$REGION" >/dev/null 2>&1 \
  || g artifacts repositories create water-buddy --repository-format=docker --location "$REGION"

say "Service accounts"
for sa in water-buddy-api water-buddy-admin github-deploy; do
  g iam service-accounts describe "$sa@$PROJECT.iam.gserviceaccount.com" >/dev/null 2>&1 || g iam service-accounts create "$sa"
done
# The admin panel (water-buddy-admin) gets no roles: its server only serves pages.
# The API: delete accounts and sign people out, send pushes, read its secrets, reach the database.
for role in firebaseauth.admin firebasecloudmessaging.admin secretmanager.secretAccessor cloudsql.client; do
  g projects add-iam-policy-binding "$PROJECT" --member "serviceAccount:$API_SA" --role "roles/$role" --condition=None >/dev/null
done
# GitHub: build images, migrate the database, deploy to Cloud Run, publish the waitlist page (Firebase Hosting).
for role in run.admin artifactregistry.writer firebasehosting.admin cloudsql.client; do
  g projects add-iam-policy-binding "$PROJECT" --member "serviceAccount:$DEPLOY_SA" --role "roles/$role" --condition=None >/dev/null
done
# ...running the services as their own two accounts only, not as any account in the project.
for sa in water-buddy-api water-buddy-admin; do
  g iam service-accounts add-iam-policy-binding "$sa@$PROJECT.iam.gserviceaccount.com" \
    --member "serviceAccount:$DEPLOY_SA" --role roles/iam.serviceAccountUser >/dev/null
done

say "Artwork storage (Cloud Storage, through its S3-compatible API)"
g storage buckets describe "gs://$BUCKET" >/dev/null 2>&1 \
  || g storage buckets create "gs://$BUCKET" --location "$REGION" --uniform-bucket-level-access
g storage buckets add-iam-policy-binding "gs://$BUCKET" --member "serviceAccount:$API_SA" --role roles/storage.objectAdmin >/dev/null

say "Secrets"
secret() { # name, value (only set when the secret is new)
  if ! g secrets describe "$1" >/dev/null 2>&1; then
    printf '%s' "$2" | g secrets create "$1" --data-file=- --replication-policy=automatic >/dev/null
  fi
}

say "Database (Cloud SQL for PostgreSQL, next to the API)"
if ! g sql instances describe "$INSTANCE" >/dev/null 2>&1; then
  # The smallest size (about $9 a month in Mumbai, 25 connections); pick a bigger tier in the console as users grow.
  g sql instances create "$INSTANCE" --database-version=POSTGRES_18 --edition=ENTERPRISE --tier=db-f1-micro --region "$REGION" \
    --storage-type=SSD --storage-size=10GB --storage-auto-increase \
    --backup-start-time=20:30 --retained-backups-count=7 --enable-point-in-time-recovery --retained-transaction-log-days=7 \
    --maintenance-window-day=SUN --maintenance-window-hour=21 --ssl-mode=ENCRYPTED_ONLY --deletion-protection --root-password="$(random)"
fi
g sql databases describe waterbuddy --instance "$INSTANCE" >/dev/null 2>&1 || g sql databases create waterbuddy --instance "$INSTANCE" >/dev/null
if ! g secrets describe db-password >/dev/null 2>&1; then
  secret db-password "$(random)"
  g sql users create waterbuddy --instance "$INSTANCE" --password "$(g secrets versions access latest --secret db-password)" >/dev/null
fi
DB_PASSWORD=$(g secrets versions access latest --secret db-password)
# Cloud Run reaches the database through the socket its connector provides; the GitHub deploy (and your PC)
# through cloud-sql-proxy on 127.0.0.1.
DATABASE_URL="postgresql://waterbuddy:$DB_PASSWORD@localhost/waterbuddy?host=/cloudsql/$CONN"
if [ "$(g secrets versions access latest --secret database-url 2>/dev/null)" != "$DATABASE_URL" ]; then
  if g secrets describe database-url >/dev/null 2>&1; then
    printf '%s' "$DATABASE_URL" | g secrets versions add database-url --data-file=- >/dev/null
  else
    secret database-url "$DATABASE_URL"
  fi
fi

if ! g secrets describe s3-access-key-id >/dev/null 2>&1; then
  HMAC=$(g storage hmac create "$API_SA" --format="value(metadata.accessId,secret)")
  secret s3-access-key-id "$(cut -f1 <<<"$HMAC")"
  secret s3-secret-access-key "$(cut -f2 <<<"$HMAC")"
fi
secret rtdn-token "$(random)"
secret cron-token "$(random)"

say "Database tables"
# Port 5433, so a local Postgres on 5432 (docker compose) doesn't get in the way.
cloud-sql-proxy --gcloud-auth --port 5433 "$CONN" >/dev/null 2>&1 &
PROXY_PID=$!
trap 'kill $PROXY_PID 2>/dev/null || true' EXIT
sleep 5
(cd "$ROOT/backend" && { [ -d node_modules ] || npm ci --silent; } \
  && DATABASE_URL="postgresql://waterbuddy:$DB_PASSWORD@127.0.0.1:5433/waterbuddy" node scripts/migrate.mjs)

say "API image"
"$GCLOUD" auth configure-docker "$REGION-docker.pkg.dev" --quiet >/dev/null
docker build -t "$REPO/api:$TAG" "$ROOT/backend"
docker push "$REPO/api:$TAG"

say "API on Cloud Run"
ENV="DB_POOL_MAX=4,FIREBASE_PROJECT_ID=$PROJECT,PLAY_PACKAGE_NAME=com.waterbuddy,STORAGE_DRIVER=s3,S3_BUCKET=$BUCKET,S3_ENDPOINT=https://storage.googleapis.com,S3_REGION=auto"
g run deploy water-buddy-api --image "$REPO/api:$TAG" --region "$REGION" \
  --allow-unauthenticated --min-instances 0 --max-instances 5 --memory 512Mi --cpu-boost \
  --service-account "$API_SA" --add-cloudsql-instances "$CONN" \
  --set-secrets "DATABASE_URL=database-url:latest,S3_ACCESS_KEY_ID=s3-access-key-id:latest,S3_SECRET_ACCESS_KEY=s3-secret-access-key:latest,RTDN_TOKEN=rtdn-token:latest,CRON_TOKEN=cron-token:latest" \
  --update-env-vars "$ENV"
API_URL=$(g run services describe water-buddy-api --region "$REGION" --format 'value(status.url)')
curl -fsS "$API_URL/health" && echo

say "Admin panel on Cloud Run"
# Firebase console → Project settings → Web API key (also in admin/.env.local).
WEB_KEY=${FIREBASE_WEB_API_KEY:?set FIREBASE_WEB_API_KEY to the Firebase Web API key}
docker build -t "$REPO/admin:$TAG" \
  --build-arg NEXT_PUBLIC_API_URL="$API_URL" \
  --build-arg NEXT_PUBLIC_FIREBASE_API_KEY="$WEB_KEY" \
  --build-arg NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN="$PROJECT.firebaseapp.com" \
  --build-arg NEXT_PUBLIC_FIREBASE_PROJECT_ID="$PROJECT" "$ROOT/admin"
docker push "$REPO/admin:$TAG"
g run deploy water-buddy-admin --image "$REPO/admin:$TAG" --region "$REGION" \
  --service-account "water-buddy-admin@$PROJECT.iam.gserviceaccount.com" --allow-unauthenticated --min-instances 0 --max-instances 3 --memory 512Mi
ADMIN_URL=$(g run services describe water-buddy-admin --region "$REGION" --format 'value(status.url)')
# Cloud Run serves each service at two addresses; the panel may be opened at either.
NUMBER=$(g projects describe "$PROJECT" --format 'value(projectNumber)')
ADMIN_ORIGINS="$ADMIN_URL https://water-buddy-admin-$NUMBER.$REGION.run.app"
# The API only answers the panel's browser requests from these addresses.
g run services update water-buddy-api --region "$REGION" --update-env-vars "ADMIN_ORIGINS=$ADMIN_ORIGINS" >/dev/null

say "Google sign-in for the admin panel's address"
TOKEN=$("$GCLOUD" auth print-access-token)
AUTH="https://identitytoolkit.googleapis.com/admin/v2/projects/$PROJECT/config"
DOMAINS=$(curl -fsS -H "Authorization: Bearer $TOKEN" -H "x-goog-user-project: $PROJECT" "$AUTH" \
  | node -e "let s='';process.stdin.on('data',d=>s+=d).on('end',()=>{const d=JSON.parse(s).authorizedDomains||[];for(const u of '$ADMIN_ORIGINS'.split(' ')){const h=new URL(u).host;if(!d.includes(h))d.push(h)}console.log(JSON.stringify({authorizedDomains:d}))})")
curl -fsS -X PATCH -H "Authorization: Bearer $TOKEN" -H "x-goog-user-project: $PROJECT" -H "Content-Type: application/json" \
  -d "$DOMAINS" "$AUTH?updateMask=authorizedDomains" >/dev/null

say "Scheduled jobs (payment check, campaigns, maintenance)"
CRON=$(g secrets versions access latest --secret cron-token)
job() { # name, schedule, path
  if g scheduler jobs describe "$1" --location "$REGION" >/dev/null 2>&1; then
    g scheduler jobs update http "$1" --location "$REGION" --schedule "$2" --uri "$API_URL$3" --update-headers "X-Cron-Token=$CRON" >/dev/null
  else
    g scheduler jobs create http "$1" --location "$REGION" --schedule "$2" --uri "$API_URL$3" --http-method POST \
      --headers "X-Cron-Token=$CRON" --time-zone UTC >/dev/null
  fi
}
job billing-reconcile "30 3 * * *" /v1/billing/reconcile
job campaigns-run "*/5 * * * *" /v1/campaigns/run
job maintenance "0 2 * * *" /v1/maintenance/run

say "GitHub: deploy every push to main from now on"
if command -v gh >/dev/null; then
  if ! gh secret list | grep -q '^GCP_SA_KEY'; then
    KEY=$(mktemp)
    # gcloud on Windows needs a Windows path.
    g iam service-accounts keys create "$(cygpath -w "$KEY" 2>/dev/null || echo "$KEY")" --iam-account "$DEPLOY_SA" >/dev/null
    gh secret set GCP_SA_KEY < "$KEY"
    rm -f "$KEY"
  fi
  # The deploy runs cloud-sql-proxy on port 5432 for the migration.
  printf '%s' "postgresql://waterbuddy:$DB_PASSWORD@127.0.0.1:5432/waterbuddy" | gh secret set DATABASE_URL
  gh variable set CLOUDSQL_INSTANCE --body "$CONN"
  gh variable set GCP_PROJECT_ID --body "$PROJECT"
  gh variable set GCP_REGION --body "$REGION"
  gh variable set FIREBASE_PROJECT_ID --body "$PROJECT"
  gh variable set FIREBASE_WEB_API_KEY --body "$WEB_KEY"
  gh variable set API_URL --body "$API_URL"
  gh variable set ADMIN_URL --body "$ADMIN_URL"
  gh variable set ADMIN_ORIGINS --body "$ADMIN_ORIGINS"
  gh variable set S3_BUCKET --body "$BUCKET"
  gh variable set S3_ENDPOINT --body "https://storage.googleapis.com"
fi

say "Done"
echo "API:         $API_URL"
echo "Admin panel: $ADMIN_URL"
echo "Next: add yourself as the first admin (with 'cloud-sql-proxy --gcloud-auth --port 5433 $CONN' running):"
echo "  cd backend && DATABASE_URL='postgresql://waterbuddy:<db-password secret>@127.0.0.1:5433/waterbuddy' node scripts/add-admin.mjs you@gmail.com owner"
