import { Controller, Get, Header, Module } from '@nestjs/common';

/**
 * Public pages Google Play asks for: a privacy policy URL and a web page that explains how to
 * delete an account. Keep them in step with the Data safety form (docs/play-store.md).
 * SUPPORT_EMAIL is the contact address shown to users.
 */
function page(title: string, body: string) {
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${title} · Water Buddy</title>
<style>
  body { font: 16px/1.6 system-ui, sans-serif; color: #1d2b4f; background: #f7f4ee; margin: 0; }
  main { max-width: 720px; margin: 0 auto; padding: 32px 20px 64px; }
  h1 { font-size: 28px; margin: 0 0 4px; }
  h2 { font-size: 19px; margin-top: 28px; }
  .muted { color: #5b6784; font-size: 14px; }
  a { color: #1f5fd6; }
</style>
</head>
<body><main>${body}</main></body>
</html>`;
}

const contact = () => {
  const email = process.env.SUPPORT_EMAIL;
  return email ? `<a href="mailto:${email}">${email}</a>` : 'the support address on our Google Play listing';
};

@Controller()
export class LegalController {
  @Get('privacy')
  @Header('Content-Type', 'text/html; charset=utf-8')
  @Header('Cache-Control', 'public, max-age=3600')
  privacy() {
    return page(
      'Privacy policy',
      `<h1>Privacy policy</h1>
<p class="muted">Last updated 19 October 2026</p>
<p>Water Buddy helps you drink enough water with the help of Koi and the other pond buddies. We collect as little as we can,
and we never sell your data. In some countries the free app shows ads (see <a href="#ads">Ads</a>); Premium has none.</p>

<h2>What we collect</h2>
<ul>
  <li><b>Your water log:</b> the time and amount of each drink you log, so your history and streaks are saved.</li>
  <li><b>Your answers when you sign up</b>, all optional: year of birth, sex, height, weight, how active your day is,
    how much you exercise and your climate, which we use only to work out your daily goal; and your daily goal, wake
    and sleep times. If you say you're pregnant or breastfeeding, that stays on your phone and is never sent to us.</li>
  <li><b>Your account:</b> if you sign up with Google, your Google account's email address (from Google Sign-In,
    through Firebase Authentication), so you can sign in on a new phone and get your history back, and so we can help
    you if you write to us. If you use the app without an account, we only get an anonymous account ID.</li>
  <li><b>The country you live in</b>, which you pick when you sign up and can change in Settings (until then, it's
    worked out from your phone's time zone or SIM card, never from GPS), and your phone's <b>app version and
    language</b>, to decide which features, offers and languages you get.</li>
  <li><b>Friends:</b> if you use Friends, the name you choose, your friend code, who you're friends with, and nudges
    you send. Friends see your name, your buddy and how much water you've had today.</li>
  <li><b>Purchases:</b> if you subscribe to Premium or buy Droplets, what you bought and when, its Google Play order
    number, and the state of your subscription (for example active or renewing on a date). Google handles the
    payment; we never see your card or bank details.</li>
  <li><b>Crash reports and app usage statistics</b> through Firebase Crashlytics and Google Analytics, to fix bugs
    and see which features help.</li>
  <li><b>Technical logs:</b> when a request from the app fails, the time, which feature, the error and the app version,
    kept for 30 days to fix problems and answer support requests. While support is helping you, they can log every
    request from your app (never what you typed or your water log itself) for up to 3 days.</li>
</ul>

<h2>The waitlist</h2>
<p>If you join the waitlist on our website, we keep your email address, the name you give (if any), the buddy you
picked, which phone you use (Android or iPhone), and which link brought you (for example a friend's share link). We use
it only to tell you when Water Buddy is ready on your phone and to give you the free month of Premium promised for
joining: when you first open the app signed in with the same email, we match it to the waitlist once. We never sell it.
To be taken off the list, write to ${contact()}.</p>

<h2 id="ads">Ads</h2>
<p>In the countries where we show ads, and only without Premium, the app shows ads from Google AdMob: a banner on some
screens, an occasional full-screen ad (after logging drinks or when the app opens), and ads you choose to watch for
Droplets, only at the times of day we set. To show and measure
them, Google may collect your phone's advertising ID, its IP address and how you interact with the ads, and, if you agree,
use them to choose ads for you. We never give Google your water log, your sign-up answers or your email address.</p>
<ul>
  <li>In the European Economic Area, the UK and Switzerland we ask for your consent first. Change it any time: open
    <b>More</b> and tap <b>Ad privacy choices</b>.</li>
  <li>You can reset or delete your advertising ID in your phone's settings (Privacy → Ads).</li>
  <li>How Google uses this data: <a href="https://policies.google.com/technologies/partner-sites">policies.google.com/technologies/partner-sites</a>.</li>
</ul>

<h2>What happens on your phone only</h2>
<p>Reminders are planned on your phone, and a reminder sound you pick stays on your phone. The peeking buddy (if you
turn it on) only draws on your screen; it doesn't read or record what other apps show.</p>

<h2>Who we share it with</h2>
<p>The services that run the app for us: Google Firebase and Google Cloud (hosting, sign-in, crash reports,
analytics). They process data on our behalf and may not use it for their own purposes. Where ads are shown, Google
AdMob, as described under <a href="#ads">Ads</a>.</p>

<h2>How long we keep it</h2>
<p>For as long as you have an account. When you delete it, your water log, settings and account are deleted from
our servers straight away; backups are overwritten within 30 days. Records of purchases (what was bought, when, and
the order number) are kept as long as tax and payment rules require, separate from everything else.</p>

<h2>Your choices</h2>
<ul>
  <li>Delete your account and data at any time: in the app, open <b>More</b> and tap
    <b>Delete my account and data</b>. See <a href="/delete-account">how to delete your account</a>.</li>
  <li>Turn reminders and the peeking pet on or off in the app's settings.</li>
</ul>

<h2>Children</h2>
<p>Water Buddy is not directed at children under 13, and we don't knowingly collect data from them.</p>

<h2>Contact</h2>
<p>Questions about privacy: ${contact()}.</p>`,
    );
  }

  @Get('delete-account')
  @Header('Content-Type', 'text/html; charset=utf-8')
  @Header('Cache-Control', 'public, max-age=3600')
  deleteAccount() {
    return page(
      'Delete your account',
      `<h1>Delete your Water Buddy account</h1>
<p>You can delete your account and all of its data yourself, right in the app:</p>
<ol>
  <li>Open Water Buddy.</li>
  <li>Tap <b>More</b> at the bottom.</li>
  <li>Tap <b>Delete my account and data</b>, then <b>Delete</b>.</li>
</ol>
<p>This deletes your water log, settings and account from your phone and from our servers straight away.
Backups are overwritten within 30 days. It can't be undone. Records of purchases (what was bought, when, and the
order number) are kept as long as tax and payment rules require.</p>
<h2>Without the app</h2>
<p>Email ${contact()} and we'll delete the account for you:</p>
<ul>
  <li>If you signed in with Google, write from that Google address.</li>
  <li>If you used the app without an account, include the <b>Support ID</b> shown at the bottom of the More screen.
  Such an account isn't linked to your name, email or phone number, so without that ID we can't tell which data is
  yours.</li>
</ul>
<p><a href="/privacy">Privacy policy</a></p>`,
    );
  }
}

@Module({ controllers: [LegalController] })
export class LegalModule {}
