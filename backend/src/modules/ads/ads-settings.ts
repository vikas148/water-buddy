import { bucket } from '../app-config/flags';

/** Screens a banner can go on (at the bottom of the screen's content). */
export const AD_SCREENS = ['stats', 'collection', 'more'] as const;
export type AdScreen = (typeof AD_SCREENS)[number];

/** What the admin panel's Ads page sets. Premium users never see ads, whatever is set here. */
export interface AdsSettings {
  /** Master switch: off means no ads anywhere. */
  enabled: boolean;
  /** Google's sample ads instead of real ones, to try everything before AdMob is set up. */
  testAds: boolean;
  /** Where: everywhere, only in these countries, or everywhere except these (ISO codes like "IN"). */
  countries: { mode: 'all' | 'only' | 'except'; list: string[] };
  /** Share of the users who qualify that get ads (0-100), for a gradual start. */
  rolloutPct: number;
  /** No ads in an account's first days. */
  newUserGraceDays: number;
  /** Watch an ad, get Droplets: the user chooses to. */
  rewarded: { enabled: boolean; adUnitId: string; droplets: number; perDay: number };
  /** A strip at the bottom of the chosen screens. */
  banner: { enabled: boolean; adUnitId: string; screens: AdScreen[] };
  /** Full screen, after logging a drink: every few drinks, never too often. */
  interstitial: { enabled: boolean; adUnitId: string; everyDrinks: number; minMinutesBetween: number; perDay: number };
}

/** Until an admin saves settings: no ads. */
export const DEFAULT_ADS: AdsSettings = {
  enabled: false,
  testAds: true,
  countries: { mode: 'only', list: [] },
  rolloutPct: 100,
  newUserGraceDays: 3,
  rewarded: { enabled: false, adUnitId: '', droplets: 20, perDay: 3 },
  banner: { enabled: false, adUnitId: '', screens: ['stats'] },
  interstitial: { enabled: false, adUnitId: '', everyDrinks: 4, minMinutesBetween: 60, perDay: 3 },
};

/** Google's sample ad units (https://developers.google.com/admob/android/test-ads): always serve test ads. */
export const TEST_AD_UNITS = {
  rewarded: 'ca-app-pub-3940256099942544/5224354917',
  banner: 'ca-app-pub-3940256099942544/9214589741',
  interstitial: 'ca-app-pub-3940256099942544/1033173712',
};

/** What the app gets in /v1/config: only what this user should see. */
export interface ClientAds {
  show: boolean;
  rewarded: { adUnitId: string; droplets: number; perDay: number; remainingToday: number } | null;
  banner: { adUnitId: string; screens: AdScreen[] } | null;
  interstitial: { adUnitId: string; everyDrinks: number; minMinutesBetween: number; perDay: number } | null;
}

export const NO_ADS: ClientAds = { show: false, rewarded: null, banner: null, interstitial: null };

export interface AdsViewer {
  userId: string;
  /** Where they live (picked in the app, else worked out from the phone). */
  country: string | null;
  premium: boolean;
  createdAt: Date;
}

const DAY_MS = 86_400_000;

/** Whether this user gets ads at all: on, not Premium, the right country, past the first days, in the rollout. */
export function eligible(s: AdsSettings, v: AdsViewer, now = new Date()): boolean {
  if (!s.enabled || v.premium) return false;
  const country = v.country?.toUpperCase() ?? null;
  const listed = country !== null && s.countries.list.includes(country);
  if (s.countries.mode === 'only' && !listed) return false;
  if (s.countries.mode === 'except' && listed) return false;
  if (now.getTime() - v.createdAt.getTime() < s.newUserGraceDays * DAY_MS) return false;
  return bucket('ads', v.userId) < s.rolloutPct;
}

/** The ads this user gets. [rewardsToday]: rewarded ads already watched today. */
export function adsFor(s: AdsSettings, v: AdsViewer, rewardsToday: number, now = new Date()): ClientAds {
  if (!eligible(s, v, now)) return NO_ADS;
  const unit = (kind: keyof typeof TEST_AD_UNITS, id: string) => (s.testAds ? TEST_AD_UNITS[kind] : id);
  const ads: ClientAds = {
    show: false,
    rewarded: s.rewarded.enabled
      ? { adUnitId: unit('rewarded', s.rewarded.adUnitId), droplets: s.rewarded.droplets, perDay: s.rewarded.perDay, remainingToday: Math.max(0, s.rewarded.perDay - rewardsToday) }
      : null,
    banner: s.banner.enabled && s.banner.screens.length ? { adUnitId: unit('banner', s.banner.adUnitId), screens: s.banner.screens } : null,
    interstitial: s.interstitial.enabled
      ? {
          adUnitId: unit('interstitial', s.interstitial.adUnitId),
          everyDrinks: s.interstitial.everyDrinks,
          minMinutesBetween: s.interstitial.minMinutesBetween,
          perDay: s.interstitial.perDay,
        }
      : null,
  };
  ads.show = !!(ads.rewarded || ads.banner || ads.interstitial);
  return ads.show ? ads : NO_ADS;
}

// --- Checking what the admin panel sends ------------------------------------------------

function obj(v: unknown, path: string): Record<string, unknown> {
  if (typeof v !== 'object' || v === null || Array.isArray(v)) throw new Error(`${path} must be an object`);
  const o = v as Record<string, unknown>;
  return o;
}

function only(o: Record<string, unknown>, keys: string[], path: string) {
  const extra = Object.keys(o).filter((k) => !keys.includes(k));
  if (extra.length) throw new Error(`${path}: unknown field ${extra.join(', ')}`);
}

function bool(v: unknown, path: string): boolean {
  if (typeof v !== 'boolean') throw new Error(`${path} must be true or false`);
  return v;
}

function int(v: unknown, path: string, min: number, max: number): number {
  if (!Number.isInteger(v) || (v as number) < min || (v as number) > max) throw new Error(`${path} must be a whole number from ${min} to ${max}`);
  return v as number;
}

const AD_UNIT = /^ca-app-pub-\d{10,20}\/\d{6,12}$/;

function adUnit(v: unknown, path: string): string {
  if (typeof v !== 'string') throw new Error(`${path} must be text`);
  const id = v.trim();
  if (id && !AD_UNIT.test(id)) throw new Error(`${path} must be an AdMob ad unit ID like ca-app-pub-1234567890123456/1234567890`);
  return id;
}

/** Returns a clean copy, or throws a readable message for the admin panel. */
export function validateAdsSettings(input: unknown): AdsSettings {
  const d = obj(input, 'ads');
  only(d, Object.keys(DEFAULT_ADS), 'ads');
  const c = obj(d.countries, 'countries');
  only(c, ['mode', 'list'], 'countries');
  if (!['all', 'only', 'except'].includes(c.mode as string)) throw new Error('countries.mode must be all, only or except');
  if (!Array.isArray(c.list) || c.list.length > 300 || !c.list.every((x) => typeof x === 'string' && /^[A-Za-z]{2}$/.test(x))) {
    throw new Error('countries.list must be two-letter country codes like IN or US');
  }
  const r = obj(d.rewarded, 'rewarded');
  only(r, Object.keys(DEFAULT_ADS.rewarded), 'rewarded');
  const b = obj(d.banner, 'banner');
  only(b, Object.keys(DEFAULT_ADS.banner), 'banner');
  if (!Array.isArray(b.screens) || !b.screens.every((x) => AD_SCREENS.includes(x as AdScreen))) {
    throw new Error(`banner.screens must be some of: ${AD_SCREENS.join(', ')}`);
  }
  const i = obj(d.interstitial, 'interstitial');
  only(i, Object.keys(DEFAULT_ADS.interstitial), 'interstitial');

  const s: AdsSettings = {
    enabled: bool(d.enabled, 'enabled'),
    testAds: bool(d.testAds, 'testAds'),
    countries: { mode: c.mode as AdsSettings['countries']['mode'], list: [...new Set((c.list as string[]).map((x) => x.toUpperCase()))].sort() },
    rolloutPct: int(d.rolloutPct, 'rolloutPct', 0, 100),
    newUserGraceDays: int(d.newUserGraceDays, 'newUserGraceDays', 0, 60),
    rewarded: {
      enabled: bool(r.enabled, 'rewarded.enabled'),
      adUnitId: adUnit(r.adUnitId, 'rewarded.adUnitId'),
      droplets: int(r.droplets, 'rewarded.droplets', 1, 200),
      perDay: int(r.perDay, 'rewarded.perDay', 1, 20),
    },
    banner: {
      enabled: bool(b.enabled, 'banner.enabled'),
      adUnitId: adUnit(b.adUnitId, 'banner.adUnitId'),
      screens: AD_SCREENS.filter((x) => (b.screens as string[]).includes(x)),
    },
    interstitial: {
      enabled: bool(i.enabled, 'interstitial.enabled'),
      adUnitId: adUnit(i.adUnitId, 'interstitial.adUnitId'),
      everyDrinks: int(i.everyDrinks, 'interstitial.everyDrinks', 1, 20),
      minMinutesBetween: int(i.minMinutesBetween, 'interstitial.minMinutesBetween', 5, 1440),
      perDay: int(i.perDay, 'interstitial.perDay', 1, 20),
    },
  };
  if (s.enabled) {
    if (s.countries.mode === 'only' && s.countries.list.length === 0) throw new Error('Pick at least one country, or choose "Everywhere"');
    if (s.banner.enabled && s.banner.screens.length === 0) throw new Error('Pick at least one screen for the banner');
    if (!s.testAds) {
      for (const [kind, f] of [['Rewarded', s.rewarded], ['Banner', s.banner], ['Full-screen', s.interstitial]] as const) {
        if (f.enabled && !f.adUnitId) throw new Error(`${kind} ads need their AdMob ad unit ID (or turn on test ads)`);
      }
    }
  }
  return s;
}
