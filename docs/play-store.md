# Google Play listing and forms

Answers for the Play Console, kept in step with what the app does. If the app starts collecting
something new, update the Data safety answers here and in the Console, and the privacy policy
(`backend/src/modules/legal/legal.controller.ts`).

## Store listing

**App name** (30): Water Buddy: Drink Water Pet

**Short description** (80): Drink more water with Koi: a cute pet, kind reminders and a pond that fills up.

**Full description:**

> Meet Koi, a tiny koi fish who lives in a pond that fills up as you drink.
>
> 💧 A daily goal that fits you: worked out from your weight, activity and climate, or set your own.
> ⏰ Gentle reminders between your wake-up and bedtime, with your choice of sound.
> ✅ Log a glass in one tap, or right from the reminder.
> 🐟 Koi's mood follows your day, and Koi loves to play: tap, stroke and cheer each other on.
> 👀 Optional: Koi peeks from the edge of your screen while you use other apps. Tap Koi for quick actions like logging a glass.
> 📈 Streaks, day, week, month and year stats, and badges.
> 👫 Add friends with a code and send each other a nudge when it's time for a glass.
> 🐸 Earn Droplets for every glass and adopt new buddies: Olli the otter, Tadpole, Bunny and more.
> ⭐ Premium: seasonal ponds, Premium-only buddies, your full history and insights in Stats, and no ads.
>
> Koi never gets sick or sad because of you. The worst that happens is a sleepy, thirsty fish hoping for a sip.
>
> Use it without an account, or sign in with Google to keep your pond on every phone.
> Water Buddy is a friendly reminder, not medical advice; talk to a doctor about your own needs.

**Category:** Health & Fitness. **Tags:** hydration, water reminder, habit tracker, virtual pet.

**Graphics** (in `screenshots/play/`): `icon-512.png` (made from the launcher icon), `feature-graphic.png`
(1024×500, from `web/feature-graphic.html`), and 2 to 8 phone screenshots. Play refuses screenshots whose long side is
more than twice the short side, so the emulator's 1080×2340 shots must be cropped or framed (9:16 is best).
Show a lived-in pond (glasses logged, a week of stats, a streak), not a brand-new account.

## Data safety

**Does your app collect or share user data?** Yes, collects and shares. Firebase and Google Cloud act as our processors (not sharing); the Google Mobile Ads SDK (AdMob) shares the data marked "shared" below with Google for ads, in the countries where the admin panel turns ads on.
Payment details are handled by Google Play; we only receive what was bought (order number, product) and the subscription's state.
**Encrypted in transit?** Yes (HTTPS only in release builds).
**Can users request deletion?** Yes: in the app (More → Delete my account and data) and at https://waterbuddy.web.app/delete-account.

| Data type | Collected | Purpose | Optional? |
|-----------|-----------|---------|-----------|
| Health and fitness → Fitness info (water logged) | Yes | App functionality | No (it's the app) |
| Personal info → Email address (signing up with Google) | Yes, only for Google accounts | App functionality, Account management | Yes |
| Personal info → Other (year of birth, sex, for the goal) | Yes, only if entered | App functionality | Yes |
| Health and fitness → Health info (height, weight, for the goal) | Yes, only if entered | App functionality | Yes |
| Health and fitness → Fitness info (activity, exercise minutes, for the goal) | Yes, only if entered | App functionality | Yes |
| App activity → App interactions | Yes; shared with Google (AdMob) | Analytics; Advertising or marketing, Fraud prevention (AdMob) | No |
| App info and performance → Crash logs, Diagnostics | Yes; diagnostics shared with Google (AdMob) | Analytics; Advertising, Fraud prevention (AdMob) | No |
| Device or other IDs (Firebase installation / anonymous user ID; the advertising ID, through AdMob) | Yes; advertising ID shared with Google (AdMob) | App functionality, Analytics; Advertising or marketing, Fraud prevention (AdMob) | No |
| Financial info → Purchase history (Premium subscription state and Droplet pack orders from Google Play) | Yes, only for buyers | App functionality | Yes |
| Personal info → Name (the name friends see) | Yes, only if entered | App functionality | Yes |
| Location → Approximate location (country: picked by the person at sign-up, until then worked out from the phone's time zone or SIM; never GPS. AdMob also works it out from the IP address) | Yes; shared with Google (AdMob) | App functionality, Analytics; Advertising, Fraud prevention (AdMob) | No |

Nothing is sold. Where ads are on (admin panel → Ads), AdMob uses the shared data above to show and measure ads; in the EEA, UK and Switzerland only after consent (Google's consent form, changed later in More → Ad privacy choices). Premium users get no ads, and the ad SDK isn't started for them.

## Other forms

- **Privacy policy URL:** https://waterbuddy.web.app/privacy
- **App access:** everything works without signing in; no special access needed for review.
- **Ads:** Yes, contains ads (Google AdMob; where and which are set in the admin panel; none for Premium).
- **Content rating:** "No" to violence, sexual content and gambling. "Yes" to in-app purchases (Premium, Droplet packs).
  Users can interact (Friends: names and nudges) when Friends is switched on in the admin panel. Expected rating:
  Everyone / 3+.
- **Target audience:** 13 and over (the privacy policy says it isn't directed at children). Play asks whether the app
  could appeal to children by accident; a cute pet may make reviewers think so. If Play decides it does, the Families
  rules apply (ads only from Families-certified networks, which AdMob is with the right settings).
- **Health apps declaration:** it's a general wellness app (hydration reminders), no medical claims.
- **Foreground service (Android 14+):** the peeking pet uses `specialUse`. Justification to paste:
  "Optional feature the user turns on: a small animated pet stays at the screen edge over other apps and
  reminds the user to drink water. It needs a foreground service to keep the overlay window alive; the
  user can turn it off from the notification or the app."
- **Display over other apps:** declared for the same optional feature; the app explains it before asking.
- **Exact alarms:** `SCHEDULE_EXACT_ALARM` for reminders at the time the user expects; falls back to inexact alarms when denied.

## First release, in order

1. Play Console → Create app: "Water Buddy: Drink Water Pet", package `com.waterbuddy`, free, app (not game).
2. GitHub → Actions → the latest **android** run → Artifacts → `WaterBuddy-bundle` → `app-release.aab`. Upload it by
   hand under Testing → Internal testing (Play wants the very first one from the Console; turn on Play App Signing).
3. Play Console → Setup → App signing: add Play's **SHA-1** to Firebase (infra/README.md section 3), or Sign in with
   Google won't work for anyone who installs from Play.
4. Setup → API access: a service account for uploads, saved as the GitHub secret `PLAY_SERVICE_ACCOUNT_JSON`. From
   then on every push to main goes to internal testing by itself.
5. The forms above, the store listing and graphics, then Premium and Droplet packs (infra/README.md sections 6 and 9).
6. The closed test below, then apply for production.

## Closed test (new personal developer accounts)

Before production, run a closed test with at least 12 testers opted in for 14 days in a row. Invite them
with an email list or a Google Group under Testing → Closed testing, share the opt-in link, and keep an eye on
the dashboard (crashes, day 1 retention) in the admin panel during those two weeks.
