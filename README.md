# Water Buddy

An Android-first hydration app. An animated pet lives in a pond that fills as you drink, peeks in from the screen edge, and friends can nudge you.

The full product and architecture spec is in [docs/Water-Buddy-Build-and-Scale-Guide.pdf](docs/Water-Buddy-Build-and-Scale-Guide.pdf).

## Monorepo layout

| Path | What | Stack |
|------|------|-------|
| `android/` | Android app (multi-module) | Kotlin, Jetpack Compose, Hilt, Room, Rive |
| `backend/` | API, with scheduled jobs called by Cloud Scheduler (modular monolith) | Node.js, NestJS, PostgreSQL |
| `admin/` | Admin panel (admin.yourapp.com) | Next.js, shadcn/ui, TanStack Table |
| `infra/` | Deployment config (Cloud Run, asia-south1) | Docker, GitHub Actions |
| `docs/` | Spec and architecture notes | |

## Key principle

The device does the work. Reminders, the mood engine, pet animation and goal maths all run on the phone.
The server only handles sync, social, payments and config.

## Local development

```bash
docker compose up -d          # Postgres
cd backend && cp .env.example .env && npm install && npm run migrate && npm run start:dev
cd admin && npm install && npm run dev
# Android: open android/ in Android Studio. Debug builds talk to the backend at
# http://10.0.2.2:8080 (your PC as seen from the emulator).
```

To send real pushes from a local server (campaigns, messages, nudges), download a key from Firebase console →
Project settings → Service accounts → Generate new private key, save it as `backend/firebase-admin.json` (ignored by
git) and set `GOOGLE_APPLICATION_CREDENTIALS=firebase-admin.json` in `backend/.env`. Without it, sends show
"Couldn't reach Firebase Cloud Messaging" in the admin panel.

Firebase Authentication needs two sign-in providers (Firebase console → Authentication → Sign-in method):
**Anonymous**, or the app can't sync, and **Google**, or nobody can sign in to the admin panel
("auth/operation-not-allowed").

## Tests

```bash
cd android && ./gradlew test                     # mood/reminder logic, sync logic
cd backend && npm run test:e2e                   # API against a real Postgres
```

`test:e2e` needs a separate database (it truncates tables):

```bash
docker compose exec postgres psql -U waterbuddy -c "CREATE DATABASE waterbuddy_test"
DATABASE_URL=postgres://waterbuddy:waterbuddy@localhost:5432/waterbuddy_test npm run migrate
npm run test:e2e   # uses waterbuddy_test; refuses any database not ending in _test
```

## Roadmap phases

0. Design (wk 1–2) · 1. MVP app (3–8) · 2. Admin v1 (6–10) · 3. Closed test + launch (9–12)
4. v1.1 Social (13–18) · 5. v1.2 Revenue (19–24) · 6. Scale (25+)
