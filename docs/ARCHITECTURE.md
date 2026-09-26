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
Workers (`backend/src/workers`): `push`, `billing`, `streaks`, `maintenance`.

## Admin panel (`admin/src/app`)

One route per module in the guide: dashboard, features, experiments, users, payments, pets, messages, campaigns, moderation, config, admins.
