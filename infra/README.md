# Infra

Region: `asia-south1` (Mumbai). Add a second region only when latency data calls for it.

| Service | Runs on | Deployed by |
|---------|---------|-------------|
| API | Cloud Run `water-buddy-api`, min 1 instance | `.github/workflows/backend.yml` on push to `main` |
| Admin panel | Cloud Run `water-buddy-admin` | `.github/workflows/admin.yml` on push to `main` |
| Android app | Google Play, internal testing track | `.github/workflows/android.yml` on push to `main` |
| PostgreSQL | Neon (free tier to start) | migrations run by the backend deploy |
| Redis | Upstash (free tier) | |
| Artwork files | Cloudflare R2 (or GCS) + optional CDN | uploaded from the admin panel |
| Sign-in, push, crash reports, analytics | Firebase | |

Each deploy job **skips itself** until its secrets exist, so CI stays green before setup.
Secrets live in GitHub and Google Secret Manager, never in the repo.

## One-time setup (needs your accounts)

Do these in order. Anything in `code font` is a name the workflows expect, so type it exactly.

### 1. Database and Redis

1. Create a Postgres database at https://console.neon.tech (region: Singapore or Mumbai if offered). Copy the connection string.
2. Create a Redis database at https://console.upstash.com (region: Mumbai). Copy the `rediss://` URL.

### 2. File storage for artwork

1. In https://dash.cloudflare.com → R2, create a bucket `water-buddy-art`.
2. Create an R2 API token with "Object Read & Write" on that bucket. Note the Access Key ID, Secret, and the S3 endpoint (`https://<account-id>.r2.cloudflarestorage.com`).
3. Optional: connect a custom domain to the bucket for a CDN (then use it as `ASSET_PUBLIC_BASE_URL`).

### 3. Google Cloud

Use the Google Cloud project that belongs to your Firebase project (`water-buddy-99490`), so sign-in tokens match.

1. Enable billing and these APIs: https://console.cloud.google.com/flows/enableapi?apiid=run.googleapis.com,artifactregistry.googleapis.com,secretmanager.googleapis.com
2. In Cloud Shell (https://shell.cloud.google.com), run:

   ```bash
   PROJECT=water-buddy-99490
   gcloud config set project $PROJECT
   gcloud artifacts repositories create water-buddy --repository-format=docker --location=asia-south1

   # Who the API runs as (Firebase Auth admin to delete accounts and sign people out, FCM for nudges).
   gcloud iam service-accounts create water-buddy-api
   gcloud projects add-iam-policy-binding $PROJECT --member=serviceAccount:water-buddy-api@$PROJECT.iam.gserviceaccount.com --role=roles/firebaseauth.admin
   gcloud projects add-iam-policy-binding $PROJECT --member=serviceAccount:water-buddy-api@$PROJECT.iam.gserviceaccount.com --role=roles/secretmanager.secretAccessor
   # Sending nudges from friends and campaigns (push notifications).
   gcloud projects add-iam-policy-binding $PROJECT --member=serviceAccount:water-buddy-api@$PROJECT.iam.gserviceaccount.com --role=roles/firebasecloudmessaging.admin

   # Who GitHub deploys as.
   gcloud iam service-accounts create github-deploy
   for role in run.admin artifactregistry.writer iam.serviceAccountUser; do
     gcloud projects add-iam-policy-binding $PROJECT --member=serviceAccount:github-deploy@$PROJECT.iam.gserviceaccount.com --role=roles/$role
   done
   gcloud iam service-accounts keys create github-deploy.json --iam-account=github-deploy@$PROJECT.iam.gserviceaccount.com

   # Secrets the API reads (paste each value when asked, then press Ctrl+D).
   for s in database-url redis-url s3-access-key-id s3-secret-access-key; do gcloud secrets create $s --data-file=-; done
   # Two random passwords for Play's notifications and the nightly check (any long random text).
   for s in rtdn-token cron-token; do openssl rand -hex 24 | tr -d '\n' | gcloud secrets create $s --data-file=-; done
   ```
3. Download `github-deploy.json` from Cloud Shell (⋮ → Download), then delete it from Cloud Shell.

### 4. GitHub settings

Repository → Settings → Secrets and variables → Actions.

**Secrets**

| Name | Value |
|------|-------|
| `GCP_SA_KEY` | the whole `github-deploy.json` file |
| `DATABASE_URL` | the Neon connection string (for running migrations) |
| `GOOGLE_SERVICES_JSON` | already set |

**Variables**

| Name | Value |
|------|-------|
| `GCP_PROJECT_ID` | `water-buddy-99490` |
| `FIREBASE_PROJECT_ID` | `water-buddy-99490` |
| `FIREBASE_WEB_API_KEY` | Firebase console → Project settings → Web API key |
| `S3_BUCKET` / `S3_ENDPOINT` | `water-buddy-art` / the R2 endpoint |
| `ASSET_PUBLIC_BASE_URL` | the R2 custom domain, or leave empty |

Push to `main` (or run the backend workflow by hand). Then:

1. Copy the API's URL from https://console.cloud.google.com/run (like `https://water-buddy-api-xxxx.a.run.app`) into a variable `API_URL`.
2. Run the admin workflow; copy the admin URL into a variable `ADMIN_URL` and run the backend workflow again (so the API accepts the panel).
3. Firebase console → Authentication → Sign-in method: make sure **Google** is enabled (the admin panel signs in with it).
   Then Settings → Authorized domains → add the admin URL's domain.
4. Add yourself as the first admin, from your PC, with `DATABASE_URL` set to the Neon string:
   `cd backend && npm run admin:add -- you@gmail.com owner`
5. On the API service in Cloud Run, add the environment variable `SUPPORT_EMAIL` with the address users should write to (shown on `/privacy` and `/delete-account`).

### 5. Google Play

See [docs/play-store.md](../docs/play-store.md) for the listing text and the Data safety answers.

1. Pay the one-time fee and create the account at https://play.google.com/console/signup (a personal account needs a closed test with **12 testers for 14 days** before production).
2. Create the app: name "Water Buddy", free, package `com.waterbuddy`.
3. Make an upload key on your PC and keep a backup somewhere safe:

   ```bash
   keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
   base64 -w0 upload.jks > upload.jks.base64   # on Windows Git Bash: base64 -w0 too
   ```
4. Build the first bundle yourself and upload it by hand once (Play needs one manual upload before the API can publish): set `WB_KEYSTORE_FILE`, `WB_KEYSTORE_PASSWORD`, `WB_KEY_ALIAS=upload`, `WB_KEY_PASSWORD`, `WB_API_URL=<API_URL>` and run `cd android && ./gradlew bundleRelease`. Upload `app/build/outputs/bundle/release/app-release.aab` to Testing → Internal testing. Opt in to Play App Signing when asked.
5. Let GitHub publish from then on: in Google Cloud create a service account `play-publisher` with a JSON key; in Play Console → Users and permissions → Invite it with "Release to testing tracks". Then add these GitHub secrets:

| Name | Value |
|------|-------|
| `UPLOAD_KEYSTORE_BASE64` | contents of `upload.jks.base64` |
| `UPLOAD_KEYSTORE_PASSWORD`, `UPLOAD_KEY_PASSWORD` | the passwords you chose |
| `UPLOAD_KEY_ALIAS` | `upload` |
| `PLAY_SERVICE_ACCOUNT_JSON` | the `play-publisher` JSON key |

Each push to `main` then uploads a new build to internal testing with a higher version code
(`VERSION_CODE_OFFSET` variable + run number; raise the offset if Play says the code is used).

### 6. Premium (Play subscriptions)

1. Play Console → Monetize → Products → Subscriptions → Create subscription with product ID `premium`.
   Add two base plans: `monthly` (auto-renewing, 1 month) and `yearly` (auto-renewing, 1 year).
   On `yearly`, add free-trial offers tagged `trial-7d` and `trial-14d` (the `trial_length` experiment picks one).
   Set prices per country (the guide suggests Rs 49-79 a month, Rs 399-599 a year to start).
2. Let the API check purchases: Play Console → Users and permissions → Invite
   `water-buddy-api@water-buddy-99490.iam.gserviceaccount.com` with "View financial data" and
   "Manage orders and subscriptions".
3. Real-time notifications, so renewals, cancellations and refunds show up right away:
   ```bash
   gcloud pubsub topics create play-billing
   gcloud pubsub topics add-iam-policy-binding play-billing --member=serviceAccount:google-play-developer-notifications@system.gserviceaccount.com --role=roles/pubsub.publisher
   gcloud pubsub subscriptions create play-billing-push --topic=play-billing \
     --push-endpoint="<API_URL>/v1/billing/rtdn?token=$(gcloud secrets versions access latest --secret=rtdn-token)"
   ```
   Then Play Console → Monetize → Monetization setup → Real-time developer notifications: topic
   `projects/water-buddy-99490/topics/play-billing`, and press "Send test notification".
4. The nightly check (catches anything a notification missed):
   ```bash
   gcloud scheduler jobs create http billing-reconcile --location=asia-south1 --schedule="30 3 * * *" \
     --uri="<API_URL>/v1/billing/reconcile" --http-method=POST \
     --headers="X-Cron-Token=$(gcloud secrets versions access latest --secret=cron-token)"
   ```
5. To test without being charged, add your Google account under Play Console → Settings → License testing.
   Purchases only work in a build installed from Play (the internal test track is fine), not a sideloaded debug build.
6. The paywall promises Premium buddies: before switching Premium on, mark at least one buddy "Premium only"
   in the admin panel (Pet catalog). Premium users still adopt it with Droplets.
7. Seasonal pond art from the artist goes in the admin panel's Art page under "Pond scene (Cherry blossom)",
   "(Autumn)" and "(Winter)". Until a theme has art, the app draws it.
8. Experiments (admin panel → Experiments): `paywall_plan` picks which plan starts selected, `trial_length`
   which trial offer is shown. Both start off; turn them on once the subscription exists.

### 9. Droplet packs (one-time purchases)

The Shop (home screen's Premium button, More → Shop, Collection → Get more) sells Droplets. It shows them
only while the `collection` feature is on.

1. Play Console → Monetize → Products → In-app products → Create product, three times, as **consumable**
   one-time products with these IDs: `droplets_500`, `droplets_1200`, `droplets_3000`. Names like
   "500 Droplets". Set prices per country (for example Rs 49, Rs 99 and Rs 199; the Shop works out the
   "Save N%" tags from Play's prices).
2. Nothing else to set up: the same service account, notifications and license testers as Premium are used.
   A refund in Play Console takes the pack's Droplets back (the balance can go below zero).
3. To change which packs exist or how many Droplets they give, set `DROPLET_PACKS` on the API
   (`droplets_500:500,droplets_1200:1200,droplets_3000:3000` by default) and the matching list in
   `android/feature/billing/.../Plans.kt` (`PACK_DROPLETS`). Sales show on the admin panel's Payments page.

### 10. Campaigns (push messages from the admin panel)

The admin panel's Campaigns page sends pushes with the API's existing FCM permission (the same as nudges).
Sending happens in batches of 500 people; "Send now" does the first batches straight away, and this job
starts scheduled campaigns and finishes big ones:

```bash
gcloud scheduler jobs create http campaigns-run --location=asia-south1 --schedule="*/5 * * * *"   --uri="<API_URL>/v1/campaigns/run" --http-method=POST   --headers="X-Cron-Token=$(gcloud secrets versions access latest --secret=cron-token)"
```

Each person gets a campaign once, and at most 2 campaigns in any 7 days. On the phone they show under
"News and tips", silently during the user's sleep hours; tapping opens the screen picked in the campaign.

## Testing a release build locally

`./gradlew assembleQa` builds the release app (shrunk by R8) that talks to the backend on your PC
(`http://10.0.2.2:8080`), signed with the debug key so it installs over a debug build. Use it to catch
shrinking problems before Play does.
