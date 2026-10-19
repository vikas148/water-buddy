import { bucket } from '../app-config/flags';

/** Screens a banner can go on (at the bottom of the screen's content). */
export const BANNER_SCREENS = ['home', 'stats', 'friends', 'collection', 'more'] as const;
export type BannerScreen = (typeof BANNER_SCREENS)[number];

/** Screens with a "watch an ad, get Droplets" card. */
export const REWARDED_SCREENS = ['shop', 'collection'] as const;
export type RewardedScreen = (typeof REWARDED_SCREENS)[number];

/** What sets off a full-screen ad: logging a drink on Home, or opening the app. */
export const INTERSTITIAL_TRIGGERS = ['drink', 'open'] as const;
export type InterstitialTrigger = (typeof INTERSTITIAL_TRIGGERS)[number];

/** A time of day ads may show, "HH:MM" to "HH:MM" in the user's own time, both minutes included. */
export interface Slot {
  from: string;
  to: string;
}

/** Everything the admin panel's Ads page sets. Premium users never see ads, whatever is set here. */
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
  /**
   * Ad hours, in each user's own time: any time, or only in these slots (like 07:00-10:00 and
   * 20:00-23:00). Each kind chooses whether it follows them. [perSlot]: at most this many of each kind
   * per slot (0: no limit), so a daily limit of 2 with a morning and a night slot and 1 per slot means
   * one in the morning and one at night.
   */
  schedule: { anyTime: boolean; slots: Slot[]; perSlot: number };
  /** Watch an ad, get Droplets: the user chooses to. */
  rewarded: {
    enabled: boolean;
    adUnitId: string;
    droplets: number;
    perDay: number;
    /** At least this long between two rewards (also keeps people from faking them). */
    minSecondsBetween: number;
    screens: RewardedScreen[];
    useSchedule: boolean;
  };
  /** A strip at the bottom of the chosen screens. */
  banner: { enabled: boolean; adUnitId: string; screens: BannerScreen[]; useSchedule: boolean };
  /** Full screen, after logging drinks and/or when the app opens. */
  interstitial: {
    enabled: boolean;
    adUnitId: string;
    triggers: InterstitialTrigger[];
    /** With the "drink" trigger: every this many drinks. */
    everyDrinks: number;
    /** Seconds after the trigger before it shows (so the pond fills first). */
    delaySeconds: number;
    minMinutesBetween: number;
    perDay: number;
    useSchedule: boolean;
  };
}

/** Until an admin saves settings: no ads. */
export const DEFAULT_ADS: AdsSettings = {
  enabled: false,
  testAds: true,
  countries: { mode: 'only', list: [] },
  rolloutPct: 100,
  newUserGraceDays: 3,
  schedule: { anyTime: true, slots: [{ from: '07:00', to: '10:00' }, { from: '20:00', to: '23:00' }], perSlot: 1 },
  rewarded: { enabled: false, adUnitId: '', droplets: 20, perDay: 2, minSecondsBetween: 30, screens: ['shop', 'collection'], useSchedule: true },
  banner: { enabled: false, adUnitId: '', screens: ['stats'], useSchedule: false },
  interstitial: { enabled: false, adUnitId: '', triggers: ['drink'], everyDrinks: 4, delaySeconds: 2, minMinutesBetween: 60, perDay: 2, useSchedule: true },
};

/** Settings saved before a field existed get its default (field by field). */
export function withDefaults(stored: Partial<AdsSettings> | null | undefined): AdsSettings {
  if (!stored) return DEFAULT_ADS;
  const d = DEFAULT_ADS;
  return {
    ...d,
    ...stored,
    countries: { ...d.countries, ...stored.countries },
    schedule: { ...d.schedule, ...stored.schedule },
    rewarded: { ...d.rewarded, ...stored.rewarded },
    banner: { ...d.banner, ...stored.banner },
    interstitial: { ...d.interstitial, ...stored.interstitial },
  };
}

/** Google's sample ad units (https://developers.google.com/admob/android/test-ads): always serve test ads. */
export const TEST_AD_UNITS = {
  rewarded: 'ca-app-pub-3940256099942544/5224354917',
  banner: 'ca-app-pub-3940256099942544/9214589741',
  interstitial: 'ca-app-pub-3940256099942544/1033173712',
};

/** When one kind may show: in these slots (empty: any time), at most [perSlot] per slot (0: no limit). */
export interface ClientTiming {
  slots: Slot[];
  perSlot: number;
}

/** What the app gets in /v1/config: only what this user should see. */
export interface ClientAds {
  show: boolean;
  rewarded:
    | (ClientTiming & { adUnitId: string; droplets: number; perDay: number; remainingToday: number; minSecondsBetween: number; screens: RewardedScreen[] })
    | null;
  banner: (ClientTiming & { adUnitId: string; screens: BannerScreen[] }) | null;
  interstitial:
    | (ClientTiming & { adUnitId: string; triggers: InterstitialTrigger[]; everyDrinks: number; delaySeconds: number; minMinutesBetween: number; perDay: number })
    | null;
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

/** The ad hours one kind follows. */
export function timingOf(s: AdsSettings, useSchedule: boolean): ClientTiming {
  return useSchedule && !s.schedule.anyTime ? { slots: s.schedule.slots, perSlot: s.schedule.perSlot } : { slots: [], perSlot: 0 };
}

/** The ads this user gets. [rewardsToday]: rewarded ads already watched today. */
export function adsFor(s: AdsSettings, v: AdsViewer, rewardsToday: number, now = new Date()): ClientAds {
  if (!eligible(s, v, now)) return NO_ADS;
  const unit = (kind: keyof typeof TEST_AD_UNITS, id: string) => (s.testAds ? TEST_AD_UNITS[kind] : id);
  const r = s.rewarded;
  const b = s.banner;
  const i = s.interstitial;
  const ads: ClientAds = {
    show: false,
    rewarded:
      r.enabled && r.screens.length
        ? {
            adUnitId: unit('rewarded', r.adUnitId),
            droplets: r.droplets,
            perDay: r.perDay,
            remainingToday: Math.max(0, r.perDay - rewardsToday),
            minSecondsBetween: r.minSecondsBetween,
            screens: r.screens,
            ...timingOf(s, r.useSchedule),
          }
        : null,
    banner: b.enabled && b.screens.length ? { adUnitId: unit('banner', b.adUnitId), screens: b.screens, ...timingOf(s, b.useSchedule) } : null,
    interstitial:
      i.enabled && i.triggers.length
        ? {
            adUnitId: unit('interstitial', i.adUnitId),
            triggers: i.triggers,
            everyDrinks: i.everyDrinks,
            delaySeconds: i.delaySeconds,
            minMinutesBetween: i.minMinutesBetween,
            perDay: i.perDay,
            ...timingOf(s, i.useSchedule),
          }
        : null,
  };
  ads.show = !!(ads.rewarded || ads.banner || ads.interstitial);
  return ads.show ? ads : NO_ADS;
}

// --- Times of day -----------------------------------------------------------------------

/** Minutes since midnight of "HH:MM". */
export function minuteOf(hhmm: string): number {
  const [h, m] = hhmm.split(':').map(Number);
  return h * 60 + m;
}

/** The slot [hhmm] falls in (minutes included at both ends), or null. */
export function slotAt(hhmm: string, slots: Slot[]): Slot | null {
  const t = minuteOf(hhmm);
  return slots.find((s) => t >= minuteOf(s.from) && t <= minuteOf(s.to)) ?? null;
}

/** "7:00 AM", for messages. */
export function clockOf(hhmm: string): string {
  const t = minuteOf(hhmm);
  const h = Math.floor(t / 60);
  return `${((h + 11) % 12) + 1}:${String(t % 60).padStart(2, '0')} ${h < 12 ? 'AM' : 'PM'}`;
}

/** The next slot to start after [hhmm]: later today, or the first one tomorrow. Null without slots. */
export function nextSlot(hhmm: string, slots: Slot[]): { slot: Slot; tomorrow: boolean } | null {
  if (!slots.length) return null;
  const t = minuteOf(hhmm);
  const sorted = [...slots].sort((a, b) => minuteOf(a.from) - minuteOf(b.from));
  const later = sorted.find((s) => minuteOf(s.from) > t);
  return later ? { slot: later, tomorrow: false } : { slot: sorted[0], tomorrow: true };
}

/** "7:00 AM-10:00 AM and 8:00 PM-11:00 PM". */
export function describeSlots(slots: Slot[]): string {
  return slots.map((s) => `${clockOf(s.from)}-${clockOf(s.to)}`).join(' and ');
}

// --- Checking what the admin panel sends ------------------------------------------------

function obj(v: unknown, path: string): Record<string, unknown> {
  if (typeof v !== 'object' || v === null || Array.isArray(v)) throw new Error(`${path} must be an object`);
  return v as Record<string, unknown>;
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

function pick<T extends string>(v: unknown, allowed: readonly T[], path: string): T[] {
  if (!Array.isArray(v) || !v.every((x) => allowed.includes(x as T))) throw new Error(`${path} must be some of: ${allowed.join(', ')}`);
  return allowed.filter((x) => (v as string[]).includes(x));
}

const AD_UNIT = /^ca-app-pub-\d{10,20}\/\d{6,12}$/;

function adUnit(v: unknown, path: string): string {
  if (typeof v !== 'string') throw new Error(`${path} must be text`);
  const id = v.trim();
  if (id && !AD_UNIT.test(id)) throw new Error(`${path} must be an AdMob ad unit ID like ca-app-pub-1234567890123456/1234567890`);
  return id;
}

function time(v: unknown): string {
  if (typeof v !== 'string' || !/^([01]\d|2[0-3]):[0-5]\d$/.test(v)) throw new Error('Times of day look like 07:00 or 20:30');
  return v;
}

/**
 * Returns a clean copy, or throws a readable message for the admin panel. Fields added after the
 * panel was loaded (an older page still open) get their defaults.
 */
export function validateAdsSettings(input: unknown): AdsSettings {
  const raw = obj(input, 'ads');
  only(raw, Object.keys(DEFAULT_ADS), 'ads');
  const d = withDefaults(raw as Partial<AdsSettings>) as unknown as Record<string, unknown>;

  const c = obj(d.countries, 'countries');
  only(c, ['mode', 'list'], 'countries');
  if (!['all', 'only', 'except'].includes(c.mode as string)) throw new Error('countries.mode must be all, only or except');
  if (!Array.isArray(c.list) || c.list.length > 300 || !c.list.every((x) => typeof x === 'string' && /^[A-Za-z]{2}$/.test(x))) {
    throw new Error('countries.list must be two-letter country codes like IN or US');
  }

  const sch = obj(d.schedule, 'schedule');
  only(sch, Object.keys(DEFAULT_ADS.schedule), 'schedule');
  if (!Array.isArray(sch.slots) || sch.slots.length > 4) throw new Error('Up to 4 times of day');
  const slots: Slot[] = (sch.slots as unknown[]).map((x, n) => {
    const o = obj(x, `schedule.slots[${n}]`);
    only(o, ['from', 'to'], `schedule.slots[${n}]`);
    const slot = { from: time(o.from), to: time(o.to) };
    if (minuteOf(slot.from) >= minuteOf(slot.to)) {
      throw new Error(`${slot.from}-${slot.to}: the start must come before the end (a time slot can't cross midnight: use 20:00-23:59)`);
    }
    return slot;
  });

  const r = obj(d.rewarded, 'rewarded');
  only(r, Object.keys(DEFAULT_ADS.rewarded), 'rewarded');
  const b = obj(d.banner, 'banner');
  only(b, Object.keys(DEFAULT_ADS.banner), 'banner');
  const i = obj(d.interstitial, 'interstitial');
  only(i, Object.keys(DEFAULT_ADS.interstitial), 'interstitial');

  const s: AdsSettings = {
    enabled: bool(d.enabled, 'enabled'),
    testAds: bool(d.testAds, 'testAds'),
    countries: { mode: c.mode as AdsSettings['countries']['mode'], list: [...new Set((c.list as string[]).map((x) => x.toUpperCase()))].sort() },
    rolloutPct: int(d.rolloutPct, 'rolloutPct', 0, 100),
    newUserGraceDays: int(d.newUserGraceDays, 'newUserGraceDays', 0, 60),
    schedule: {
      anyTime: bool(sch.anyTime, 'schedule.anyTime'),
      slots: slots.sort((a, b2) => minuteOf(a.from) - minuteOf(b2.from)),
      perSlot: int(sch.perSlot, 'schedule.perSlot', 0, 20),
    },
    rewarded: {
      enabled: bool(r.enabled, 'rewarded.enabled'),
      adUnitId: adUnit(r.adUnitId, 'rewarded.adUnitId'),
      droplets: int(r.droplets, 'rewarded.droplets', 1, 200),
      perDay: int(r.perDay, 'rewarded.perDay', 1, 20),
      minSecondsBetween: int(r.minSecondsBetween, 'rewarded.minSecondsBetween', 10, 86_400),
      screens: pick(r.screens, REWARDED_SCREENS, 'rewarded.screens'),
      useSchedule: bool(r.useSchedule, 'rewarded.useSchedule'),
    },
    banner: {
      enabled: bool(b.enabled, 'banner.enabled'),
      adUnitId: adUnit(b.adUnitId, 'banner.adUnitId'),
      screens: pick(b.screens, BANNER_SCREENS, 'banner.screens'),
      useSchedule: bool(b.useSchedule, 'banner.useSchedule'),
    },
    interstitial: {
      enabled: bool(i.enabled, 'interstitial.enabled'),
      adUnitId: adUnit(i.adUnitId, 'interstitial.adUnitId'),
      triggers: pick(i.triggers, INTERSTITIAL_TRIGGERS, 'interstitial.triggers'),
      everyDrinks: int(i.everyDrinks, 'interstitial.everyDrinks', 1, 20),
      delaySeconds: int(i.delaySeconds, 'interstitial.delaySeconds', 0, 30),
      minMinutesBetween: int(i.minMinutesBetween, 'interstitial.minMinutesBetween', 5, 1440),
      perDay: int(i.perDay, 'interstitial.perDay', 1, 20),
      useSchedule: bool(i.useSchedule, 'interstitial.useSchedule'),
    },
  };

  if (s.enabled) {
    if (s.countries.mode === 'only' && s.countries.list.length === 0) throw new Error('Pick at least one country, or choose "Everywhere"');
    if (!s.schedule.anyTime && s.schedule.slots.length === 0) throw new Error('Add at least one time of day, or choose "Any time"');
    if (s.rewarded.enabled && s.rewarded.screens.length === 0) throw new Error('Pick at least one screen for the rewarded ad card');
    if (s.banner.enabled && s.banner.screens.length === 0) throw new Error('Pick at least one screen for the banner');
    if (s.interstitial.enabled && s.interstitial.triggers.length === 0) throw new Error('Pick when full-screen ads show (after drinks, or when the app opens)');
    if (!s.testAds) {
      for (const [kind, f] of [['Rewarded', s.rewarded], ['Banner', s.banner], ['Full-screen', s.interstitial]] as const) {
        if (f.enabled && !f.adUnitId) throw new Error(`${kind} ads need their AdMob ad unit ID (or turn on test ads)`);
      }
    }
  }
  return s;
}
