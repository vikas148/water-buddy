# Water Buddy

An Android-first hydration app. An animated pet lives in a pond that fills as you drink, peeks in from the screen edge, and friends can nudge you.

The full product and architecture spec is in [docs/Water-Buddy-Build-and-Scale-Guide.pdf](docs/Water-Buddy-Build-and-Scale-Guide.pdf).

## Monorepo layout

| Path | What | Stack |
|------|------|-------|
| `android/` | Android app (multi-module) | Kotlin, Jetpack Compose, Hilt, Room, Rive |
| `backend/` | API + background workers (modular monolith) | Node.js, NestJS, PostgreSQL, Redis, BullMQ |
| `admin/` | Admin panel (admin.yourapp.com) | Next.js, shadcn/ui, TanStack Table |
| `infra/` | Deployment config (Cloud Run, asia-south1) | Docker, GitHub Actions |
| `docs/` | Spec and architecture notes | |

## Key principle

The device does the work. Reminders, the mood engine, pet animation and goal maths all run on the phone.
The server only handles sync, social, payments and config.

## Local development

```bash
docker compose up -d          # Postgres + Redis
cd backend && npm install && npm run migrate && npm run start:dev
cd admin && npm install && npm run dev
# Android: open android/ in Android Studio
```

## Roadmap phases

0. Design (wk 1–2) · 1. MVP app (3–8) · 2. Admin v1 (6–10) · 3. Closed test + launch (9–12)
4. v1.1 Social (13–18) · 5. v1.2 Revenue (19–24) · 6. Scale (25+)
