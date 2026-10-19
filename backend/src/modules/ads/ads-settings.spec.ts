import {
  adsFor,
  AdsSettings,
  AdsViewer,
  DEFAULT_ADS,
  describeSlots,
  eligible,
  nextSlot,
  NO_ADS,
  slotAt,
  TEST_AD_UNITS,
  validateAdsSettings,
  withDefaults,
} from './ads-settings';

const REAL = 'ca-app-pub-1234567890123456/1234567890';

/** Ads on in India, all three kinds, real units, any time. */
const on = (change: Partial<AdsSettings> = {}): AdsSettings => ({
  ...DEFAULT_ADS,
  enabled: true,
  testAds: false,
  countries: { mode: 'only', list: ['IN'] },
  newUserGraceDays: 0,
  rewarded: { ...DEFAULT_ADS.rewarded, enabled: true, adUnitId: REAL },
  banner: { ...DEFAULT_ADS.banner, enabled: true, adUnitId: REAL },
  interstitial: { ...DEFAULT_ADS.interstitial, enabled: true, adUnitId: REAL },
  ...change,
});

const MORNING_NIGHT = { anyTime: false, slots: [{ from: '07:00', to: '10:00' }, { from: '20:00', to: '23:00' }], perSlot: 1 };

const now = new Date('2026-10-19T10:00:00Z');
const viewer = (change: Partial<AdsViewer> = {}): AdsViewer => ({
  userId: '00000000-0000-4000-8000-000000000001',
  country: 'IN',
  premium: false,
  createdAt: new Date('2026-10-01T00:00:00Z'),
  ...change,
});

describe('ads settings', () => {
  it('shows nothing until an admin turns ads on', () => {
    expect(adsFor(DEFAULT_ADS, viewer(), 0, now)).toEqual(NO_ADS);
  });

  it('follows the country rules', () => {
    expect(eligible(on(), viewer(), now)).toBe(true);
    expect(eligible(on(), viewer({ country: 'US' }), now)).toBe(false);
    expect(eligible(on(), viewer({ country: null }), now)).toBe(false); // "only" needs a known country
    const except = on({ countries: { mode: 'except', list: ['IN'] } });
    expect(eligible(except, viewer(), now)).toBe(false);
    expect(eligible(except, viewer({ country: 'US' }), now)).toBe(true);
    expect(eligible(on({ countries: { mode: 'all', list: [] } }), viewer({ country: null }), now)).toBe(true);
  });

  it('never shows ads to Premium, new accounts, or users outside the rollout', () => {
    expect(eligible(on(), viewer({ premium: true }), now)).toBe(false);
    expect(eligible(on({ newUserGraceDays: 3 }), viewer({ createdAt: new Date('2026-10-18T00:00:00Z') }), now)).toBe(false);
    expect(eligible(on({ newUserGraceDays: 3 }), viewer({ createdAt: new Date('2026-10-15T00:00:00Z') }), now)).toBe(true);
    expect(eligible(on({ rolloutPct: 0 }), viewer(), now)).toBe(false);
  });

  it('sends each kind that is on, with its screens and rewards left today, or Google test units in test mode', () => {
    const ads = adsFor(on(), viewer(), 1, now);
    expect(ads).toMatchObject({
      show: true,
      rewarded: { adUnitId: REAL, droplets: 20, perDay: 2, remainingToday: 1, minSecondsBetween: 30, screens: ['shop', 'collection'], slots: [], perSlot: 0 },
      banner: { screens: ['stats'], slots: [] },
      interstitial: { triggers: ['drink'], everyDrinks: 4, delaySeconds: 2 },
    });
    expect(adsFor(on(), viewer(), 5, now).rewarded?.remainingToday).toBe(0);
    const test = adsFor(on({ testAds: true }), viewer(), 0, now);
    expect(test.rewarded?.adUnitId).toBe(TEST_AD_UNITS.rewarded);
    expect(test.interstitial?.adUnitId).toBe(TEST_AD_UNITS.interstitial);
    const none = on({ rewarded: { ...on().rewarded, enabled: false }, banner: { ...on().banner, enabled: false }, interstitial: { ...on().interstitial, enabled: false } });
    expect(adsFor(none, viewer(), 0, now)).toEqual(NO_ADS);
  });

  it('gives the ad hours to the kinds that follow them', () => {
    const s = on({ schedule: MORNING_NIGHT, banner: { ...on().banner, useSchedule: false } });
    const ads = adsFor(s, viewer(), 0, now);
    expect(ads.rewarded).toMatchObject({ slots: MORNING_NIGHT.slots, perSlot: 1 });
    expect(ads.interstitial).toMatchObject({ slots: MORNING_NIGHT.slots, perSlot: 1 });
    expect(ads.banner).toMatchObject({ slots: [], perSlot: 0 }); // the banner shows any time
  });

  it('works out times of day', () => {
    const slots = MORNING_NIGHT.slots;
    expect(slotAt('07:00', slots)).toEqual(slots[0]);
    expect(slotAt('10:00', slots)).toEqual(slots[0]); // the last minute counts
    expect(slotAt('10:01', slots)).toBeNull();
    expect(slotAt('21:30', slots)).toEqual(slots[1]);
    expect(nextSlot('12:00', slots)).toEqual({ slot: slots[1], tomorrow: false });
    expect(nextSlot('23:30', slots)).toEqual({ slot: slots[0], tomorrow: true });
    expect(describeSlots(slots)).toBe('7:00 AM-10:00 AM and 8:00 PM-11:00 PM');
  });

  it('checks what the admin panel sends, with readable messages', () => {
    expect(validateAdsSettings(on({ countries: { mode: 'only', list: ['in', 'us', 'IN'] } })).countries.list).toEqual(['IN', 'US']);
    expect(() => validateAdsSettings({ ...on(), extra: 1 })).toThrow('unknown field extra');
    expect(() => validateAdsSettings(on({ countries: { mode: 'only', list: [] } }))).toThrow('Pick at least one country');
    expect(() => validateAdsSettings(on({ countries: { mode: 'only', list: ['India'] } }))).toThrow('two-letter');
    expect(() => validateAdsSettings(on({ rewarded: { ...on().rewarded, adUnitId: '' } }))).toThrow('Rewarded ads need their AdMob ad unit ID');
    expect(() => validateAdsSettings(on({ rewarded: { ...on().rewarded, adUnitId: 'abc' } }))).toThrow('AdMob ad unit ID like');
    expect(() => validateAdsSettings(on({ rewarded: { ...on().rewarded, perDay: 50 } }))).toThrow('rewarded.perDay must be a whole number from 1 to 20');
    expect(() => validateAdsSettings(on({ schedule: { ...MORNING_NIGHT, slots: [{ from: '22:00', to: '01:00' }] } }))).toThrow("can't cross midnight");
    expect(() => validateAdsSettings(on({ schedule: { ...MORNING_NIGHT, slots: [{ from: '7am', to: '10:00' }] } }))).toThrow('07:00');
    expect(() => validateAdsSettings(on({ schedule: { ...MORNING_NIGHT, slots: [] } }))).toThrow('at least one time of day');
    expect(() => validateAdsSettings(on({ interstitial: { ...on().interstitial, triggers: [] } }))).toThrow('when full-screen ads show');
    expect(validateAdsSettings(on({ schedule: { ...MORNING_NIGHT, slots: [{ from: '20:00', to: '23:00' }, { from: '07:00', to: '10:00' }] } })).schedule.slots[0].from).toBe('07:00');
    // Test ads need no unit IDs.
    expect(validateAdsSettings(on({ testAds: true, rewarded: { ...on().rewarded, adUnitId: '' } })).testAds).toBe(true);
    expect(validateAdsSettings(DEFAULT_ADS)).toEqual(DEFAULT_ADS);
  });

  it('fills in fields added later, for settings saved before them', () => {
    const old = { ...on(), schedule: undefined, rewarded: { enabled: true, adUnitId: REAL, droplets: 20, perDay: 3 } } as unknown as Partial<AdsSettings>;
    const s = withDefaults(old);
    expect(s.schedule).toEqual(DEFAULT_ADS.schedule);
    expect(s.rewarded).toMatchObject({ perDay: 3, screens: ['shop', 'collection'], minSecondsBetween: 30, useSchedule: true });
    expect(validateAdsSettings(old).rewarded.perDay).toBe(3);
  });
});
