# Architecture notes

The source of truth is [Water-Buddy-Build-and-Scale-Guide.pdf](Water-Buddy-Build-and-Scale-Guide.pdf). This file records how the repo maps to it.

## Android modules (`android/`)

| Module | Guide section |
|--------|---------------|
| `app` | Navigation, DI, onboarding |
| `core:model` | Shared data types |
| `core:mood` | Mood engine, goal calculator, reminder spacing. Pure Kotlin so it's unit-testable |
| `core:data` | Room DB, DataStore, repositories, offline-first sync |
| `core:network` | Retrofit client, Firebase token handling |
| `feature:today` | Pond screen, log drink, progress ring |
| `feature:pet` | Rive player, collection/shop |
| `feature:remind` | AlarmManager scheduling, notification actions, boot receiver |
| `feature:overlay` | Foreground service + edge-peek window |
| `feature:social` | Friends, nudges, shared pond (v1.1+) |
| `feature:billing` | Play Billing, paywall (v1.2) |

Differs from the guide: the mood engine lives in `core:mood` instead of `feature:pet`. Pond, overlay and notifications all use it, and features should not depend on each other.

## Backend modules (`backend/src/modules`)

`auth`, `users` (/v1/me), `logs`, `stats`, `app-config`, `pets`, `friends`, `billing`, `devices`, `notifications`, `admin` (/admin/*).
Scheduled jobs are plain HTTP endpoints that Cloud Scheduler calls with `X-Cron-Token`: `POST /v1/billing/reconcile`
(nightly), `/v1/campaigns/run` (every 5 minutes) and `/v1/maintenance/run` (daily: a `drink_logs` partition per month,
made ahead and filled from the default partition; forgetting stale phones and old rows). No queue or Redis.

## Admin panel (`admin/src/app`)

One route per module in the guide: dashboard, features, experiments, users, payments, pets, messages, campaigns, moderation, config, admins.

- **Revenue & growth** (`/revenue`): MRR, ARR, churn, ARPPU, LTV, revenue by month and retention by signup month, all
  worked out from the `payments` ledger (one row per Google Play order: each subscription charge, renewal and Droplet
  pack; refunds marked). Billing adds a row whenever it sees a new paid order ID, from verify, a Play notification or
  the nightly check. CSV exports of the months and of the ledger; definitions are on the page.
- **Server logs** (`/logs`): failed requests (4xx, 5xx) with route, user and app version, warnings and errors the
  server logs (`ServerLogger`), and per-route traffic per hour (`api_stats`). Support can turn on detailed logging for
  one user (every request, up to 3 days). Kept 30 days (traffic 90). See `backend/src/common/server-logs`.
- **Users** (`/users`): filters (country, status, Premium, drank water lately, away, joined, pushes, app version) that
  are the same as a campaign audience (`campaigns/audience.ts`), a by-country overview (`GET /admin/users/countries`),
  and notifications to ticked people (direct messages, up to 100, outside the weekly limit) or to everyone matching
  (a campaign).
- **User page** (`/users/[id]`): activity timeline (water, days, Droplets, buddies, payments, friends, errors, support
  actions, notifications), notifications sent to them (and a box to send one), that user's server logs, Premium presets up to 10 years, "Re-check with Google Play", taking Droplets back.
  Users are found by ID, Support ID, name or Play order number.
- **Message packs** (`/messages`): the buddy's lines per mood and language (English and Hindi), served to the app in
  `/v1/config` (the user's language, English where a mood has none). Lines missing on the server stay built into the
  app (`core/mood/MessagePacks.kt`).
- **Campaigns** (`/campaigns`): pushes to an audience (country, Premium or free, active, away, new, app version, chosen
  users), with a reach estimate, a test send to one phone, send now or scheduled. `CampaignsService` sends in batches
  of 500 in user-id order and remembers where it got to; `POST /v1/campaigns/run` (Cloud Scheduler) starts scheduled
  ones and continues. Once per person, at most 2 a week. The app shows them in the "News and tips" channel
  (`CampaignNotifier`) and opens `waterbuddy://open/<screen>`, reporting the tap for the open rate. Direct messages
  (kind `direct`, sends recorded as source `message`) use the "Messages from Water Buddy" channel.
