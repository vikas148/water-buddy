import { adsFor, AdsSettings, AdsViewer, DEFAULT_ADS, eligible, NO_ADS, TEST_AD_UNITS, validateAdsSettings } from './ads-settings';

const REAL = 'ca-app-pub-1234567890123456/1234567890';

/** Ads on in India, all three kinds, real units. */
const on = (change: Partial<AdsSettings> = {}): AdsSettings => ({
  ...DEFAULT_ADS,
  enabled: true,
  testAds: false,
  countries: { mode: 'only', list: ['IN'] },
  newUserGraceDays: 0,
  rewarded: { enabled: true, adUnitId: REAL, droplets: 20, perDay: 3 },
  banner: { enabled: true, adUnitId: REAL, screens: ['stats'] },
  interstitial: { enabled: true, adUnitId: REAL, everyDrinks: 4, minMinutesBetween: 60, perDay: 3 },
  ...change,
});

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

  it('sends each kind that is on, with the rewards left today, or Google test units in test mode', () => {
    const ads = adsFor(on(), viewer(), 1, now);
    expect(ads).toMatchObject({ show: true, rewarded: { adUnitId: REAL, droplets: 20, perDay: 3, remainingToday: 2 }, banner: { screens: ['stats'] } });
    expect(adsFor(on(), viewer(), 5, now).rewarded?.remainingToday).toBe(0);
    const test = adsFor(on({ testAds: true }), viewer(), 0, now);
    expect(test.rewarded?.adUnitId).toBe(TEST_AD_UNITS.rewarded);
    expect(test.interstitial?.adUnitId).toBe(TEST_AD_UNITS.interstitial);
    // On, but every kind off: nothing to show.
    const none = on({ rewarded: { ...on().rewarded, enabled: false }, banner: { ...on().banner, enabled: false }, interstitial: { ...on().interstitial, enabled: false } });
    expect(adsFor(none, viewer(), 0, now)).toEqual(NO_ADS);
  });

  it('checks what the admin panel sends, with readable messages', () => {
    expect(validateAdsSettings(on({ countries: { mode: 'only', list: ['in', 'us', 'IN'] } })).countries.list).toEqual(['IN', 'US']);
    expect(() => validateAdsSettings({ ...on(), extra: 1 })).toThrow('unknown field extra');
    expect(() => validateAdsSettings(on({ countries: { mode: 'only', list: [] } }))).toThrow('Pick at least one country');
    expect(() => validateAdsSettings(on({ countries: { mode: 'only', list: ['India'] } }))).toThrow('two-letter');
    expect(() => validateAdsSettings(on({ rewarded: { ...on().rewarded, adUnitId: '' } }))).toThrow('Rewarded ads need their AdMob ad unit ID');
    expect(() => validateAdsSettings(on({ rewarded: { ...on().rewarded, adUnitId: 'abc' } }))).toThrow('AdMob ad unit ID like');
    expect(() => validateAdsSettings(on({ rewarded: { ...on().rewarded, perDay: 50 } }))).toThrow('rewarded.perDay must be a whole number from 1 to 20');
    // Test ads need no unit IDs; switched off, nothing is required.
    expect(validateAdsSettings(on({ testAds: true, rewarded: { ...on().rewarded, adUnitId: '' } })).testAds).toBe(true);
    expect(validateAdsSettings(DEFAULT_ADS)).toEqual(DEFAULT_ADS);
  });
});
