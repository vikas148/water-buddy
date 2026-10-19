# Infra

Region: `asia-south1` (Mumbai). Add a second region only when latency data calls for it.

| Service | Runs on | Deployed by |
|---------|---------|-------------|
| API | Cloud Run `water-buddy-api` (sleeps when idle; set `API_MIN_INSTANCES=1` to keep one warm) | `.github/workflows/backend.yml` on push to `main` |
| Admin panel | Cloud Run `water-buddy-admin` | `.github/workflows/admin.yml` on push to `main` |
| Android app | A signed APK to share (GitHub Actions artifact), then Google Play | `.github/workflows/android.yml` on push to `main` |
| PostgreSQL 18 | Cloud SQL `water-buddy-db` in Mumbai, next to the API (smallest size, `db-f1-micro`; daily backups, 7 days of undo) | migrations run by the backend deploy, through cloud-sql-proxy |
| Artwork files | Cloud Storage bucket `<project>-art`, through its S3-compatible API | uploaded from the admin panel |
| Scheduled jobs | Cloud Scheduler: nightly payment check, campaigns every 5 minutes, daily maintenance | `infra/deploy-first-time.sh` |
| Sign-in, push, crash reports, analytics | Firebase | |

Each deploy job **skips itself** until its secrets exist, so CI stays green before setup.
Secrets live in GitHub and Google Secret Manager, never in the repo.

## One-time setup

### 1. Accounts (only you can do these)

1. Turn on billing for the Firebase project's Google Cloud project: Firebase console → ⚙️ → Usage and billing →
   **Blaze** plan. Cloud Run, Scheduler (3 jobs) and Secret Manager have free tiers that cover a small app;
   the database (Cloud SQL) is about $9 a month at the smallest size, plus a little for storage and backups.
2. Firebase console → Authentication → Sign-in method: **Google** and **Anonymous** both enabled.

### 2. Deploy from your PC

With the [Google Cloud CLI](https://cloud.google.com/sdk/docs/install) (`gcloud auth login` as a project owner),
Docker, the GitHub CLI (`gh auth login`) and
[cloud-sql-proxy](https://cloud.google.com/sql/docs/postgres/sql-proxy#install) on the PATH:

```bash
PROJECT=water-buddy-99490 bash infra/deploy-first-time.sh
```

It turns on the Google Cloud services, creates the service accounts, the database, storage bucket and secrets,
creates the tables, deploys the API and admin panel, allows the admin panel's address for Google sign-in, creates
the three scheduled jobs, and sets the GitHub secrets and variables (`GCP_SA_KEY`, `DATABASE_URL`,
`CLOUDSQL_INSTANCE`, `GCP_PROJECT_ID`, `API_URL`, `ADMIN_URL`, ...) so every push to `main` deploys from then on.
It's safe to run again.

The database is only reachable through Google's connector, never straight from the internet. Cloud Run uses it
built in; from your PC, run `cloud-sql-proxy --gcloud-auth --port 5433 water-buddy-99490:asia-south1:water-buddy-db`
and connect to `postgresql://waterbuddy:<password>@127.0.0.1:5433/waterbuddy` (the password is the `db-password`
secret: `gcloud secrets versions access latest --secret=db-password`). Port 5433 keeps it apart from the local
Postgres on 5432. To grow, pick a bigger machine on the instance in the Cloud SQL console (a minute or two of
downtime) and raise `DB_POOL_MAX` in `.github/workflows/backend.yml` to match: the smallest size allows 25
connections, `db-g1-small` 50.

Then:

1. Add yourself as the first admin, with the proxy running:
   `cd backend && DATABASE_URL='postgresql://waterbuddy:<password>@127.0.0.1:5433/waterbuddy' node scripts/add-admin.mjs you@gmail.com owner`
2. On the API service in Cloud Run, add the environment variable `SUPPORT_EMAIL` with the address users should
   write to (shown on `/privacy` and `/delete-account`).

### 3. Google sign-in in the app

Firebase needs the SHA-1 fingerprint of every key the app is signed with (debug, the upload key, and later Play
App Signing's key from Play Console → Setup → App signing): Firebase console → Project settings → Your apps →
Android → Add fingerprint. Then download `google-services.json` again into `android/app/` and update the
`GOOGLE_SERVICES_JSON` secret (`gh secret set GOOGLE_SERVICES_JSON < android/app/google-services.json`), so it
contains the Google sign-in client. Without it the app offers "Use without an account" only.

### 4. A shareable app

The upload key lives outside the repo (`C:\Users\<you>\.water-buddy\upload.jks`, passwords in
`upload-key.properties` next to it). **Back both up**; Play needs the same key for every update. For GitHub to
build a signed APK on every push (Actions → the run → Artifacts → `WaterBuddy-apk`), set the secrets
`UPLOAD_KEYSTORE_BASE64` (`base64 -w0 upload.jks`), `UPLOAD_KEYSTORE_PASSWORD`, `UPLOAD_KEY_ALIAS` (`upload`) and
`UPLOAD_KEY_PASSWORD`. To build one on your PC:

```bash
cd android && WB_API_URL=<API_URL>/ WB_KEYSTORE_FILE=... WB_KEYSTORE_PASSWORD=... WB_KEY_ALIAS=upload WB_KEY_PASSWORD=... ./gradlew assembleRelease
```

People install it by opening the file on their phone and allowing installs from that app (Chrome, Files,
WhatsApp...). When the app is on Play, they uninstall this copy first: Play signs apps with its own key.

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
Sending happens in batches of 500 people; "Send now" does the first batches straight away, and the
`campaigns-run` job (every 5 minutes, created by `deploy-first-time.sh`) starts scheduled campaigns and
finishes big ones.

Each person gets a campaign once, and at most 2 campaigns in any 7 days. On the phone they show under
"News and tips", silently during the user's sleep hours; tapping opens the screen picked in the campaign.

### 11. Ads (AdMob)

The admin panel's **Ads** page decides everything about ads: the countries (everywhere, only some, or all but
some), a rollout %, no ads in a new account's first days, ad hours (any time, or time slots in each user's own time,
with a limit per slot), and each kind on its own: rewarded (watch an ad for Droplets: which screens, amount, daily
limit, seconds between), a banner on chosen screens, and full-screen ads after logging drinks and/or when the app opens
(every few drinks, a delay, minutes apart, a daily limit). Each kind chooses whether it follows the ad hours; the page
sums up what a free user gets. For "2 a day, morning or night": time slots 07:00-10:00 and 20:00-23:00, 1 per slot,
and a daily limit of 2. Ads are off until it's saved, Premium never sees them, and they never show in the
peeking pet or notifications. Turn on **Test ads** there to try everything with Google's sample ads first.

1. Create an AdMob account at https://admob.google.com with the Google account that owns the Play listing, then
   Apps → Add app → Android → Water Buddy (link it to the Play listing once it's live).
2. Its app ID (`ca-app-pub-…~…`) goes in the GitHub variable `ADMOB_APP_ID`; the next build uses it. Without it,
   builds use Google's sample app ID, which only ever serves test ads.
3. Create three ad units (Rewarded, Banner, Interstitial) and paste their IDs into the Ads page, then turn Test ads
   off. The rewarded unit's reward amount in AdMob doesn't matter: the admin panel sets the Droplets.
4. Privacy & messaging → European regulations → create and publish a message for Water Buddy: it's the consent form
   the app shows in the EEA, UK and Switzerland. People change their choice later in More → Ad privacy choices.
5. AdMob asks for `app-ads.txt` on the website in the Play listing: put the line AdMob shows you
   (`google.com, pub-…, DIRECT, f08c47fec0942fa0`) in `web/public/app-ads.txt` and push.
6. Play Console → App content → Ads: "Yes, my app contains ads", and update Data safety as in
   [docs/play-store.md](../docs/play-store.md).

### 12. Security (only you can do these)

The code side is covered (sign-in checked on every request, roles checked on the server, masked personal data,
limits on guessing friend codes, locked-down headers, the database reachable only through Google's connector). These
steps are account settings, so they're yours:

1. **The admin panel's own account, with no permissions.** Its server only serves pages, but until this exists it
   runs as Google's default account, which has Editor on the whole project:
   ```bash
   gcloud iam service-accounts create water-buddy-admin --project water-buddy-99490 --display-name "Admin panel"
   ```
   Then GitHub → Actions → admin → Run workflow (the deploy switches to it by itself).
2. **Take Editor away from the default account** once step 1 is deployed (nothing runs as it then):
   ```bash
   gcloud projects remove-iam-policy-binding water-buddy-99490 --role roles/editor \
     --member serviceAccount:615901292208-compute@developer.gserviceaccount.com
   ```
3. **2-Step Verification** on every Google account that's an admin (admin panel → Admins), and on your GitHub and
   Google Play accounts. Admin sign-in is Google sign-in, so an admin's Google password is the panel's password.
4. **Let GitHub deploy as the two app accounts only**, not as any account in the project:
   ```bash
   for sa in water-buddy-api water-buddy-admin; do
     gcloud iam service-accounts add-iam-policy-binding "$sa@water-buddy-99490.iam.gserviceaccount.com" --project water-buddy-99490 \
       --member serviceAccount:github-deploy@water-buddy-99490.iam.gserviceaccount.com --role roles/iam.serviceAccountUser
   done
   gcloud projects remove-iam-policy-binding water-buddy-99490 --role roles/iam.serviceAccountUser \
     --member serviceAccount:github-deploy@water-buddy-99490.iam.gserviceaccount.com
   ```
5. Later: GitHub signs in to Google Cloud with a key file (`GCP_SA_KEY`) that never expires. Workload Identity
   Federation replaces it with short-lived sign-ins only this repository can get. Firebase App Check (Play Integrity)
   would also stop scripts that pretend to be the app.

## The waitlist page

`web/public` is the sign-up page at https://waterbuddy.web.app (Firebase Hosting, site `waterbuddy`). Sign-ups go to
`POST /v1/waitlist` on the API: Hosting forwards `/v1/waitlist` and `/privacy` to Cloud Run (`web/firebase.json`), so the
page and the API share one address. The admin panel's Waitlist page shows them, with a CSV download.

- Publish: pushing to main runs `.github/workflows/web.yml`; by hand, `python infra/deploy-web.py` (signed in with gcloud).
- Try it locally: run the API on :8080, then `python web/dev-server.py` and open http://localhost:3001
  (on the Android emulator, http://10.0.2.2:3001).
- Link preview: `web/og-card.html` renders `public/og.png` (command at the top of that file).

## Testing a release build locally

`./gradlew assembleQa` builds the release app (shrunk by R8) that talks to the backend on your PC
(`http://10.0.2.2:8080`), signed with the debug key so it installs over a debug build. Use it to catch
shrinking problems before Play does.
