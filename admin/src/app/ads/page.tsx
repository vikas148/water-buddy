'use client';

import { useEffect, useState } from 'react';
import { countryLabel } from '@/components/notify';
import { Badge, Button, Card, ErrorBox, Field, formatDate, inputClass, PageHeader, useLoad, useReasonPrompt } from '@/components/ui';
import { adminFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';

type Screen = 'stats' | 'collection' | 'more';

interface AdsSettings {
  enabled: boolean;
  testAds: boolean;
  countries: { mode: 'all' | 'only' | 'except'; list: string[] };
  rolloutPct: number;
  newUserGraceDays: number;
  rewarded: { enabled: boolean; adUnitId: string; droplets: number; perDay: number };
  banner: { enabled: boolean; adUnitId: string; screens: Screen[] };
  interstitial: { enabled: boolean; adUnitId: string; everyDrinks: number; minMinutesBetween: number; perDay: number };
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

const SCREENS: { key: Screen; label: string }[] = [
  { key: 'stats', label: 'Stats' },
  { key: 'collection', label: 'Collection' },
  { key: 'more', label: 'More (settings)' },
];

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
  const changed = JSON.stringify(s) !== JSON.stringify(data.settings);
  const toggleCountry = (code: string) =>
    set({ countries: { ...s.countries, list: s.countries.list.includes(code) ? s.countries.list.filter((c) => c !== code) : [...s.countries.list, code].sort() } });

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
        Where and which ads show in the app. Premium users never see ads, and ads never appear in the peeking pet or in notifications.
      </PageHeader>
      {dialog}

      <Card>
        <div className="flex items-start gap-4">
          <div className="flex-1">
            <h2 className="font-medium text-slate-900">Show ads</h2>
            <p className="text-sm text-slate-600">The main switch. Off: no ads anywhere, whatever is set below.</p>
          </div>
          <Toggle on={s.enabled} onChange={(on) => set({ enabled: on })} label="Show ads" disabled={!canEdit} />
        </div>
        <div className="mt-3 flex flex-wrap gap-3 text-sm text-slate-600">
          <span>
            Rewarded ads watched: <b>{data.stats.rewards24h}</b> in the last day, <b>{data.stats.rewards7d}</b> in 7 days by {data.stats.viewers7d}{' '}
            {data.stats.viewers7d === 1 ? 'person' : 'people'} ({data.stats.droplets7d.toLocaleString()} Droplets given)
          </span>
          <span>· Earnings are in your AdMob account.</span>
        </div>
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
              disabled={!canEdit}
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
                disabled={!canEdit}
                onClick={() => toggleCountry(c.country)}
                className={`rounded-full px-3 py-1 text-xs font-medium ${s.countries.list.includes(c.country) ? 'bg-blue-600 text-white' : 'bg-slate-100 text-slate-700 hover:bg-slate-200'}`}
              >
                {countryLabel(c.country)} · {c.users.toLocaleString()}
              </button>
            ))}
            {s.countries.list
              .filter((c) => !known.has(c))
              .map((c) => (
                <button key={c} type="button" disabled={!canEdit} onClick={() => toggleCountry(c)} className="rounded-full bg-blue-600 px-3 py-1 text-xs font-medium text-white">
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
          <NumberField label="Rollout %" hint="Start with a share of them, then raise it." value={s.rolloutPct} min={0} max={100} onChange={(n) => set({ rolloutPct: n })} disabled={!canEdit} />
          <NumberField label="No ads for new accounts (days)" hint="Let people enjoy the app first." value={s.newUserGraceDays} min={0} max={60} onChange={(n) => set({ newUserGraceDays: n })} disabled={!canEdit} />
        </div>
      </Card>

      <Section
        title="Rewarded: watch an ad, get Droplets"
        about="People choose to watch (a button in the Shop and Collection). The friendliest kind."
        on={s.rewarded.enabled}
        onToggle={(on) => set({ rewarded: { ...s.rewarded, enabled: on } })}
        disabled={!canEdit}
      >
        <Field label="AdMob ad unit ID" hint="Rewarded ad unit, from your AdMob account.">
          <input value={s.rewarded.adUnitId} disabled={!canEdit} onChange={(e) => set({ rewarded: { ...s.rewarded, adUnitId: e.target.value.trim() } })} placeholder="ca-app-pub-…/…" className={inputClass} />
        </Field>
        <NumberField label="Droplets per ad" value={s.rewarded.droplets} min={1} max={200} onChange={(n) => set({ rewarded: { ...s.rewarded, droplets: n } })} disabled={!canEdit} />
        <NumberField label="Ads per day, per person" value={s.rewarded.perDay} min={1} max={20} onChange={(n) => set({ rewarded: { ...s.rewarded, perDay: n } })} disabled={!canEdit} />
      </Section>

      <Section
        title="Banner"
        about="A strip at the bottom of the screens picked."
        on={s.banner.enabled}
        onToggle={(on) => set({ banner: { ...s.banner, enabled: on } })}
        disabled={!canEdit}
      >
        <Field label="AdMob ad unit ID" hint="Banner ad unit, from your AdMob account.">
          <input value={s.banner.adUnitId} disabled={!canEdit} onChange={(e) => set({ banner: { ...s.banner, adUnitId: e.target.value.trim() } })} placeholder="ca-app-pub-…/…" className={inputClass} />
        </Field>
        <Field label="Screens">
          <div className="flex flex-wrap gap-3">
            {SCREENS.map(({ key, label }) => (
              <label key={key} className="flex items-center gap-1.5 text-sm">
                <input
                  type="checkbox"
                  disabled={!canEdit}
                  checked={s.banner.screens.includes(key)}
                  onChange={(e) => set({ banner: { ...s.banner, screens: e.target.checked ? [...s.banner.screens, key] : s.banner.screens.filter((x) => x !== key) } })}
                />
                {label}
              </label>
            ))}
          </div>
        </Field>
      </Section>

      <Section
        title="Full screen"
        about="Shown after logging a drink, now and then. The most annoying kind: keep it rare."
        on={s.interstitial.enabled}
        onToggle={(on) => set({ interstitial: { ...s.interstitial, enabled: on } })}
        disabled={!canEdit}
      >
        <Field label="AdMob ad unit ID" hint="Interstitial ad unit, from your AdMob account.">
          <input value={s.interstitial.adUnitId} disabled={!canEdit} onChange={(e) => set({ interstitial: { ...s.interstitial, adUnitId: e.target.value.trim() } })} placeholder="ca-app-pub-…/…" className={inputClass} />
        </Field>
        <NumberField label="Every … drinks" value={s.interstitial.everyDrinks} min={1} max={20} onChange={(n) => set({ interstitial: { ...s.interstitial, everyDrinks: n } })} disabled={!canEdit} />
        <NumberField label="At least … minutes apart" value={s.interstitial.minMinutesBetween} min={5} max={1440} onChange={(n) => set({ interstitial: { ...s.interstitial, minMinutesBetween: n } })} disabled={!canEdit} />
        <NumberField label="At most … a day" value={s.interstitial.perDay} min={1} max={20} onChange={(n) => set({ interstitial: { ...s.interstitial, perDay: n } })} disabled={!canEdit} />
      </Section>

      <Card>
        <div className="flex items-start gap-4">
          <div className="flex-1">
            <h2 className="font-medium text-slate-900">
              Test ads {s.testAds && <Badge tone="amber">on</Badge>}
            </h2>
            <p className="text-sm text-slate-600">
              Google&apos;s sample ads instead of real ones: try everything before your AdMob account is approved. They earn nothing, so turn this off for launch.
            </p>
          </div>
          <Toggle on={s.testAds} onChange={(on) => set({ testAds: on })} label="Test ads" disabled={!canEdit} />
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
