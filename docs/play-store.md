# Google Play listing and forms

Answers for the Play Console, kept in step with what the app does. If the app starts collecting
something new, update the Data safety answers here and in the Console, and the privacy policy
(`backend/src/modules/legal/legal.controller.ts`).

## Store listing

**App name** (30): Water Buddy: Drink Water Pet

**Short description** (80): Drink water with Olli the otter. Cute reminders, a pond that fills as you sip.

**Full description:**

> Meet Olli, a baby otter who lives in a pond that fills up as you drink.
>
> 💧 A daily goal that fits you: based on your weight, activity and the weather where you are.
> ⏰ Smart reminders that adapt to what you've already had, and go quiet at night.
> ✅ Log a glass right from the notification: Done, Snooze or Skip.
> 🦦 Olli's mood follows your day: sleepy in the morning, full after lunch, proud in the evening.
> 👀 Optional: Olli peeks from the edge of your screen while you use other apps. Tap for quick actions, swipe up to log a glass.
> 📈 Streaks, weekly stats and achievements.
>
> Olli never gets sick or sad because of you. The worst that happens is a sleepy, thirsty otter hoping for a sip.
>
> No sign-up needed. Water Buddy is a friendly reminder, not medical advice; talk to a doctor about your own needs.

**Category:** Health & Fitness. **Tags:** hydration, water reminder, habit tracker, virtual pet.

**Graphics needed** (from the artist, see `docs/design/artist-brief.md`): 512×512 icon, 1024×500 feature graphic,
at least 4 phone screenshots (home pond, peeking Olli, stats, reminder notification).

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
- **Content rating:** answer "No" to violence, sexual content, gambling, user-generated content (until friends ship). Expected rating: Everyone / 3+.
- **Target audience:** 13 and over (the privacy policy says it isn't directed at children).
- **Health apps declaration:** it's a general wellness app (hydration reminders), no medical claims.
- **Foreground service (Android 14+):** the peeking pet uses `specialUse`. Justification to paste:
  "Optional feature the user turns on: a small animated pet stays at the screen edge over other apps and
  reminds the user to drink water. It needs a foreground service to keep the overlay window alive; the
  user can turn it off from the notification or the app."
- **Display over other apps:** declared for the same optional feature; the app explains it before asking.
- **Exact alarms:** `SCHEDULE_EXACT_ALARM` for reminders at the time the user expects; falls back to inexact alarms when denied.

## Closed test (new personal developer accounts)

Before production, run a closed test with at least 12 testers opted in for 14 days in a row. Invite them
with an email list or a Google Group under Testing → Closed testing, share the opt-in link, and keep an eye on
the dashboard (crashes, day 1 retention) in the admin panel during those two weeks.
