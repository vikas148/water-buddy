'use client';

import { useEffect, useState } from 'react';
import { countryLabel } from '@/components/notify';
import { Badge, Button, Card, ErrorBox, Field, formatDate, inputClass, PageHeader, useLoad, useReasonPrompt } from '@/components/ui';
import { adminFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';

type BannerScreen = 'home' | 'stats' | 'friends' | 'collection' | 'more';
type RewardedScreen = 'shop' | 'collection';
type Trigger = 'drink' | 'open';
interface Slot {
  from: string;
  to: string;
}

interface AdsSettings {
  enabled: boolean;
  testAds: boolean;
  countries: { mode: 'all' | 'only' | 'except'; list: string[] };
  rolloutPct: number;
  newUserGraceDays: number;
  schedule: { anyTime: boolean; slots: Slot[]; perSlot: number };
  rewarded: { enabled: boolean; adUnitId: string; droplets: number; perDay: number; minSecondsBetween: number; screens: RewardedScreen[]; useSchedule: boolean };
  banner: { enabled: boolean; adUnitId: string; screens: BannerScreen[]; useSchedule: boolean };
  interstitial: {
    enabled: boolean;
    adUnitId: string;
    triggers: Trigger[];
    everyDrinks: number;
    delaySeconds: number;
    minMinutesBetween: number;
    perDay: number;
    useSchedule: boolean;
  };
}

interface AdsPage {
  settings: AdsSettings;
  updatedAt: string | null;
  updatedBy: string | null;
  stats: { rewards24h: number; rewards7d: number; droplets7d: number; viewers7d: number };
}

interface CountryRow {
  country: string;
  users: number;
  premium: number;
  opened7d: number;
}

const BANNER_SCREENS: { key: BannerScreen; label: string }[] = [
  { key: 'home', label: 'Home' },
  { key: 'stats', label: 'Stats' },
  { key: 'friends', label: 'Friends' },
  { key: 'collection', label: 'Collection' },
  { key: 'more', label: 'More (settings)' },
];
const REWARDED_SCREENS: { key: RewardedScreen; label: string }[] = [
  { key: 'shop', label: 'Shop' },
  { key: 'collection', label: 'Collection' },
];
const TRIGGERS: { key: Trigger; label: string }[] = [
  { key: 'drink', label: 'After logging drinks' },
  { key: 'open', label: 'When the app opens' },
];
const PRESETS: { label: string; slot: Slot }[] = [
  { label: 'Morning 7-10', slot: { from: '07:00', to: '10:00' } },
  { label: 'Afternoon 13-16', slot: { from: '13:00', to: '16:00' } },
  { label: 'Night 20-23', slot: { from: '20:00', to: '23:00' } },
];

function clock(hhmm: string) {
  const [h, m] = hhmm.split(':').map(Number);
  return `${((h + 11) % 12) + 1}:${String(m).padStart(2, '0')} ${h < 12 ? 'AM' : 'PM'}`;
}

function Toggle({ on, onChange, label, disabled }: { on: boolean; onChange: (on: boolean) => void; label: string; disabled?: boolean }) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={on}
      aria-label={label}
      disabled={disabled}
      onClick={() => onChange(!on)}
      className={`relative h-6 w-11 shrink-0 rounded-full transition ${on ? 'bg-blue-600' : 'bg-slate-300'} disabled:opacity-50`}
    >
      <span className={`absolute top-0.5 h-5 w-5 rounded-full bg-white shadow transition ${on ? 'left-[22px]' : 'left-0.5'}`} />
    </button>
  );
}

function NumberField({ label, hint, value, onChange, min, max, disabled }: { label: string; hint?: string; value: number; onChange: (n: number) => void; min: number; max: number; disabled?: boolean }) {
  return (
    <Field label={label} hint={hint}>
      <input
        type="number"
        min={min}
        max={max}
        value={value}
        disabled={disabled}
        onChange={(e) => onChange(Math.max(min, Math.min(max, Math.round(Number(e.target.value) || min))))}
        className={`${inputClass} w-28`}
      />
    </Field>
  );
}

function Checks<T extends string>({ label, options, value, onChange, disabled }: { label: string; options: { key: T; label: string }[]; value: T[]; onChange: (v: T[]) => void; disabled?: boolean }) {
  return (
    <Field label={label}>
      <div className="flex flex-wrap gap-x-4 gap-y-1">
        {options.map(({ key, label: text }) => (
          <label key={key} className="flex items-center gap-1.5 text-sm">
            <input
              type="checkbox"
              disabled={disabled}
              checked={value.includes(key)}
              onChange={(e) => onChange(e.target.checked ? [...value, key] : value.filter((x) => x !== key))}
            />
            {text}
          </label>
        ))}
      </div>
    </Field>
  );
}

function FollowHours({ value, onChange, anyTime, disabled }: { value: boolean; onChange: (v: boolean) => void; anyTime: boolean; disabled?: boolean }) {
  return (
    <label className="flex items-center gap-1.5 text-sm sm:col-span-2">
      <input type="checkbox" checked={value} disabled={disabled} onChange={(e) => onChange(e.target.checked)} />
      Only during the ad hours{anyTime ? ' (set to any time above)' : ''}
    </label>
  );
}

/** One kind of ad: a switch and its settings. */
function Section({ title, about, on, onToggle, disabled, children }: { title: string; about: string; on: boolean; onToggle: (on: boolean) => void; disabled?: boolean; children: React.ReactNode }) {
  return (
    <Card>
      <div className="flex items-start gap-4">
        <div className="flex-1">
          <h2 className="font-medium text-slate-900">{title}</h2>
          <p className="text-sm text-slate-600">{about}</p>
        </div>
        <Toggle on={on} onChange={onToggle} label={title} disabled={disabled} />
      </div>
      {on && <div className="mt-4 grid gap-4 sm:grid-cols-2">{children}</div>}
    </Card>
  );
}

/** What one free user in the chosen countries gets, in plain words. */
function summary(s: AdsSettings): string[] {
  if (!s.enabled) return ['Ads are off: nobody sees any.'];
  const hours = s.schedule.anyTime ? '' : s.schedule.slots.map((x) => `${clock(x.from)}-${clock(x.to)}`).join(' and ');
  const timing = (follows: boolean) => {
    if (!follows || s.schedule.anyTime) return 'at any time';
    return `only ${hours}${s.schedule.perSlot > 0 ? `, at most ${s.schedule.perSlot} per time slot` : ''}`;
  };
  const out: string[] = [];
  if (s.rewarded.enabled) {
    out.push(`Rewarded: up to ${s.rewarded.perDay} a day, ${s.rewarded.droplets} Droplets each, ${timing(s.rewarded.useSchedule)} (in ${s.rewarded.screens.join(' and ') || 'no screen'}).`);
  }
  if (s.banner.enabled) out.push(`Banner: on ${s.banner.screens.join(', ') || 'no screen'}, ${timing(s.banner.useSchedule)}.`);
  if (s.interstitial.enabled) {
    const when = s.interstitial.triggers
      .map((t) => (t === 'drink' ? `every ${s.interstitial.everyDrinks} ${s.interstitial.everyDrinks === 1 ? 'drink' : 'drinks'}` : 'when the app opens'))
      .join(' or ');
    out.push(`Full screen: ${when}, at most ${s.interstitial.perDay} a day, ${s.interstitial.minMinutesBetween} minutes apart, ${timing(s.interstitial.useSchedule)}.`);
  }
  if (!out.length) out.push('Ads are on, but every kind is off: nobody sees any.');
  return out;
}

export default function AdsPage() {
  const { state } = useAuth();
  const canEdit = state.status === 'signed-in' && ['owner', 'admin'].includes(state.admin.role);
  const { data, error, setData } = useLoad(() => adminFetch<AdsPage>('/ads'));
  // Users per country, for the chips and the estimate (not every role can see it).
  const { data: countries } = useLoad(() => adminFetch<CountryRow[]>('/users/countries').catch(() => []));
  const [s, setS] = useState<AdsSettings | null>(null);
  const [other, setOther] = useState('');
  const [saveError, setSaveError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const { ask, dialog } = useReasonPrompt();

  useEffect(() => {
    if (data && !s) setS(data.settings);
  }, [data, s]);

  if (error) return <ErrorBox error={error} />;
  if (!data || !s) return <p className="text-slate-500">Loading…</p>;

  const set = (change: Partial<AdsSettings>) => setS({ ...s, ...change });
  const ro = !canEdit;
  const changed = JSON.stringify(s) !== JSON.stringify(data.settings);
  const toggleCountry = (code: string) =>
    set({ countries: { ...s.countries, list: s.countries.list.includes(code) ? s.countries.list.filter((c) => c !== code) : [...s.countries.list, code].sort() } });
  const setSlot = (i: number, slot: Slot) => set({ schedule: { ...s.schedule, slots: s.schedule.slots.map((x, n) => (n === i ? slot : x)) } });

  // Free users (not Premium) in the countries chosen, before the rollout % and the new-account days.
  const reached = (countries ?? []).filter((c) => {
    if (s.countries.mode === 'all') return true;
    const listed = s.countries.list.includes(c.country);
    return s.countries.mode === 'only' ? listed : !listed;
  });
  const free = reached.reduce((n, c) => n + Math.max(0, c.users - c.premium), 0);
  const recent = reached.reduce((n, c) => n + c.opened7d, 0);
  const known = new Set((countries ?? []).map((c) => c.country));

  const save = async () => {
    const reason = await ask(s.enabled ? 'Save ad settings' : 'Save with ads off', {
      detail: 'Phones pick this up the next time they open the app (within a few hours at most).',
      danger: data.settings.enabled && !s.enabled,
    });
    if (!reason) return;
    setSaving(true);
    try {
      const next = await adminFetch<AdsPage>('/ads', { method: 'PUT', body: JSON.stringify({ settings: s, reason }) });
      setData(next);
      setS(next.settings);
      setSaveError(null);
    } catch (e) {
      setSaveError(e instanceof Error ? e.message : 'Could not save');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="max-w-4xl space-y-4">
      <PageHeader title="Ads">
        Everything about ads in the app. Premium users never see ads, and ads never appear in the peeking pet or in notifications. Times are each
        user&apos;s own local time.
      </PageHeader>
      {dialog}

      <Card>
        <div className="flex items-start gap-4">
          <div className="flex-1">
            <h2 className="font-medium text-slate-900">Show ads</h2>
            <p className="text-sm text-slate-600">The main switch. Off: no ads anywhere, whatever is set below.</p>
          </div>
          <Toggle on={s.enabled} onChange={(on) => set({ enabled: on })} label="Show ads" disabled={ro} />
        </div>
        <div className="mt-3 rounded-xl bg-slate-50 p-3 text-sm text-slate-700">
          <div className="mb-1 font-medium text-slate-900">What a free user {s.countries.mode === 'all' ? '' : 'in these countries '}gets</div>
          <ul className="list-disc space-y-0.5 pl-5">
            {summary(s).map((line) => (
              <li key={line}>{line}</li>
            ))}
          </ul>
        </div>
        <p className="mt-3 text-sm text-slate-600">
          Rewarded ads watched: <b>{data.stats.rewards24h}</b> in the last day, <b>{data.stats.rewards7d}</b> in 7 days by {data.stats.viewers7d}{' '}
          {data.stats.viewers7d === 1 ? 'person' : 'people'} ({data.stats.droplets7d.toLocaleString()} Droplets given). Earnings are in your AdMob account.
        </p>
      </Card>

      <Card>
        <h2 className="font-medium text-slate-900">Who sees ads</h2>
        <div className="mt-3 flex flex-wrap gap-2">
          {(
            [
              ['all', 'Everywhere'],
              ['only', 'Only in these countries'],
              ['except', 'Everywhere except these countries'],
            ] as const
          ).map(([mode, label]) => (
            <button
              key={mode}
              type="button"
              disabled={ro}
              onClick={() => set({ countries: { ...s.countries, mode } })}
              className={`rounded-full px-3 py-1.5 text-sm font-medium ${s.countries.mode === mode ? 'bg-blue-600 text-white' : 'bg-slate-100 text-slate-700 hover:bg-slate-200'}`}
            >
              {label}
            </button>
          ))}
        </div>
        {s.countries.mode !== 'all' && (
          <div className="mt-3 flex flex-wrap items-center gap-1.5">
            {(countries ?? []).map((c) => (
              <button
                key={c.country}
                type="button"
                disabled={ro}
                onClick={() => toggleCountry(c.country)}
                className={`rounded-full px-3 py-1 text-xs font-medium ${s.countries.list.includes(c.country) ? 'bg-blue-600 text-white' : 'bg-slate-100 text-slate-700 hover:bg-slate-200'}`}
              >
                {countryLabel(c.country)} · {c.users.toLocaleString()}
              </button>
            ))}
            {s.countries.list
              .filter((c) => !known.has(c))
              .map((c) => (
                <button key={c} type="button" disabled={ro} onClick={() => toggleCountry(c)} className="rounded-full bg-blue-600 px-3 py-1 text-xs font-medium text-white">
                  {countryLabel(c)} ✕
                </button>
              ))}
            {canEdit && (
              <input
                value={other}
                onChange={(e) => setOther(e.target.value.replace(/[^a-z]/gi, '').toUpperCase().slice(0, 2))}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && other.length === 2) {
                    e.preventDefault();
                    if (!s.countries.list.includes(other)) toggleCountry(other);
                    setOther('');
                  }
                }}
                placeholder="Other: code + Enter"
                className={`${inputClass} w-40`}
                aria-label="Add a country by its two-letter code"
              />
            )}
          </div>
        )}
        <p className="mt-3 text-sm text-slate-700">
          About <b>{free.toLocaleString()}</b> free users are in {s.countries.mode === 'all' ? 'all countries' : 'these countries'} ({recent.toLocaleString()} opened the app
          this week).
        </p>
        <div className="mt-4 grid gap-4 sm:grid-cols-2">
          <NumberField label="Rollout %" hint="Start with a share of them, then raise it." value={s.rolloutPct} min={0} max={100} onChange={(n) => set({ rolloutPct: n })} disabled={ro} />
          <NumberField label="No ads for new accounts (days)" hint="Let people enjoy the app first." value={s.newUserGraceDays} min={0} max={60} onChange={(n) => set({ newUserGraceDays: n })} disabled={ro} />
        </div>
      </Card>

      <Card>
        <h2 className="font-medium text-slate-900">Ad hours</h2>
        <p className="text-sm text-slate-600">When ads may show, in each user&apos;s own time. Each kind below chooses whether it follows these hours.</p>
        <div className="mt-3 flex flex-wrap gap-2">
          {(
            [
              [true, 'Any time'],
              [false, 'Only at these times'],
            ] as const
          ).map(([anyTime, label]) => (
            <button
              key={label}
              type="button"
              disabled={ro}
              onClick={() => set({ schedule: { ...s.schedule, anyTime } })}
              className={`rounded-full px-3 py-1.5 text-sm font-medium ${s.schedule.anyTime === anyTime ? 'bg-blue-600 text-white' : 'bg-slate-100 text-slate-700 hover:bg-slate-200'}`}
            >
              {label}
            </button>
          ))}
        </div>
        {!s.schedule.anyTime && (
          <div className="mt-4 space-y-3">
            {s.schedule.slots.map((slot, i) => (
              <div key={i} className="flex flex-wrap items-center gap-2 text-sm">
                <span className="w-16 text-slate-600">Slot {i + 1}</span>
                <input type="time" value={slot.from} disabled={ro} onChange={(e) => setSlot(i, { ...slot, from: e.target.value })} className={`${inputClass} w-32`} aria-label={`Slot ${i + 1} starts`} />
                <span>to</span>
                <input type="time" value={slot.to} disabled={ro} onChange={(e) => setSlot(i, { ...slot, to: e.target.value })} className={`${inputClass} w-32`} aria-label={`Slot ${i + 1} ends`} />
                {canEdit && (
                  <Button variant="ghost" onClick={() => set({ schedule: { ...s.schedule, slots: s.schedule.slots.filter((_, n) => n !== i) } })}>
                    Remove
                  </Button>
                )}
              </div>
            ))}
            {canEdit && s.schedule.slots.length < 4 && (
              <div className="flex flex-wrap items-center gap-2">
                <span className="text-sm text-slate-600">Add:</span>
                {PRESETS.map((p) => (
                  <Button key={p.label} onClick={() => set({ schedule: { ...s.schedule, slots: [...s.schedule.slots, p.slot] } })}>
                    {p.label}
                  </Button>
                ))}
              </div>
            )}
            <NumberField
              label="Ads of each kind per time slot"
              hint="1 with a morning and a night slot and a daily limit of 2: one in the morning, one at night. 0: no limit."
              value={s.schedule.perSlot}
              min={0}
              max={20}
              onChange={(n) => set({ schedule: { ...s.schedule, perSlot: n } })}
              disabled={ro}
            />
          </div>
        )}
      </Card>

      <Section
        title="Rewarded: watch an ad, get Droplets"
        about="People choose to watch, from a card on the screens picked. The friendliest kind."
        on={s.rewarded.enabled}
        onToggle={(on) => set({ rewarded: { ...s.rewarded, enabled: on } })}
        disabled={ro}
      >
        <Field label="AdMob ad unit ID" hint="Rewarded ad unit, from your AdMob account.">
          <input value={s.rewarded.adUnitId} disabled={ro} onChange={(e) => set({ rewarded: { ...s.rewarded, adUnitId: e.target.value.trim() } })} placeholder="ca-app-pub-…/…" className={inputClass} />
        </Field>
        <Checks label="Card on" options={REWARDED_SCREENS} value={s.rewarded.screens} onChange={(screens) => set({ rewarded: { ...s.rewarded, screens } })} disabled={ro} />
        <NumberField label="Droplets per ad" value={s.rewarded.droplets} min={1} max={200} onChange={(n) => set({ rewarded: { ...s.rewarded, droplets: n } })} disabled={ro} />
        <NumberField label="Ads per day, per person" value={s.rewarded.perDay} min={1} max={20} onChange={(n) => set({ rewarded: { ...s.rewarded, perDay: n } })} disabled={ro} />
        <NumberField
          label="Seconds between two ads"
          hint="At least 10; also stops faked rewards."
          value={s.rewarded.minSecondsBetween}
          min={10}
          max={86400}
          onChange={(n) => set({ rewarded: { ...s.rewarded, minSecondsBetween: n } })}
          disabled={ro}
        />
        <FollowHours value={s.rewarded.useSchedule} anyTime={s.schedule.anyTime} onChange={(v) => set({ rewarded: { ...s.rewarded, useSchedule: v } })} disabled={ro} />
      </Section>

      <Section title="Banner" about="A strip at the bottom of the screens picked." on={s.banner.enabled} onToggle={(on) => set({ banner: { ...s.banner, enabled: on } })} disabled={ro}>
        <Field label="AdMob ad unit ID" hint="Banner ad unit, from your AdMob account.">
          <input value={s.banner.adUnitId} disabled={ro} onChange={(e) => set({ banner: { ...s.banner, adUnitId: e.target.value.trim() } })} placeholder="ca-app-pub-…/…" className={inputClass} />
        </Field>
        <Checks label="Screens" options={BANNER_SCREENS} value={s.banner.screens} onChange={(screens) => set({ banner: { ...s.banner, screens } })} disabled={ro} />
        <FollowHours value={s.banner.useSchedule} anyTime={s.schedule.anyTime} onChange={(v) => set({ banner: { ...s.banner, useSchedule: v } })} disabled={ro} />
      </Section>

      <Section
        title="Full screen"
        about="Covers the screen until closed. The most annoying kind: keep it rare."
        on={s.interstitial.enabled}
        onToggle={(on) => set({ interstitial: { ...s.interstitial, enabled: on } })}
        disabled={ro}
      >
        <Field label="AdMob ad unit ID" hint="Interstitial ad unit, from your AdMob account.">
          <input
            value={s.interstitial.adUnitId}
            disabled={ro}
            onChange={(e) => set({ interstitial: { ...s.interstitial, adUnitId: e.target.value.trim() } })}
            placeholder="ca-app-pub-…/…"
            className={inputClass}
          />
        </Field>
        <Checks label="Show" options={TRIGGERS} value={s.interstitial.triggers} onChange={(triggers) => set({ interstitial: { ...s.interstitial, triggers } })} disabled={ro} />
        {s.interstitial.triggers.includes('drink') && (
          <NumberField label="Every … drinks" value={s.interstitial.everyDrinks} min={1} max={20} onChange={(n) => set({ interstitial: { ...s.interstitial, everyDrinks: n } })} disabled={ro} />
        )}
        <NumberField
          label="Seconds before it shows"
          hint="Lets the pond fill (or the app open) first."
          value={s.interstitial.delaySeconds}
          min={0}
          max={30}
          onChange={(n) => set({ interstitial: { ...s.interstitial, delaySeconds: n } })}
          disabled={ro}
        />
        <NumberField label="At least … minutes apart" value={s.interstitial.minMinutesBetween} min={5} max={1440} onChange={(n) => set({ interstitial: { ...s.interstitial, minMinutesBetween: n } })} disabled={ro} />
        <NumberField label="At most … a day" value={s.interstitial.perDay} min={1} max={20} onChange={(n) => set({ interstitial: { ...s.interstitial, perDay: n } })} disabled={ro} />
        <FollowHours value={s.interstitial.useSchedule} anyTime={s.schedule.anyTime} onChange={(v) => set({ interstitial: { ...s.interstitial, useSchedule: v } })} disabled={ro} />
      </Section>

      <Card>
        <div className="flex items-start gap-4">
          <div className="flex-1">
            <h2 className="font-medium text-slate-900">Test ads {s.testAds && <Badge tone="amber">on</Badge>}</h2>
            <p className="text-sm text-slate-600">
              Google&apos;s sample ads instead of real ones: try everything before your AdMob account is approved. They earn nothing, so turn this off for launch.
            </p>
          </div>
          <Toggle on={s.testAds} onChange={(on) => set({ testAds: on })} label="Test ads" disabled={ro} />
        </div>
      </Card>

      <ErrorBox error={saveError} />
      <div className="flex items-center gap-3">
        {canEdit && (
          <Button variant="primary" disabled={!changed || saving} onClick={save}>
            {saving ? 'Saving…' : 'Save'}
          </Button>
        )}
        {changed && canEdit && (
          <Button variant="ghost" onClick={() => setS(data.settings)}>
            Undo changes
          </Button>
        )}
        <span className="text-xs text-slate-500">
          Last saved {formatDate(data.updatedAt)}
          {data.updatedBy ? ` by ${data.updatedBy}` : ''}
        </span>
      </div>
    </div>
  );
}
