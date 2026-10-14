'use client';

import Link from 'next/link';
import { useParams, useRouter } from 'next/navigation';
import { useCallback, useEffect, useState } from 'react';
import { LogList, type LogEntry } from '@/components/log-list';
import { countryLabel, NotifyForm, type SentCampaign } from '@/components/notify';
import { Badge, Button, Card, ErrorBox, formatDate, inputClass, useLoad, useReasonPrompt } from '@/components/ui';
import { adminFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';
import { formatMicros } from '@/lib/money';

interface UserDetail {
  id: string;
  name: string | null;
  city: string | null;
  country: string | null;
  countryChosen: boolean;
  tz: string;
  status: string;
  createdAt: string;
  lastSeenAt: string | null;
  appVersion: number | null;
  goalMl: number | null;
  overlayMode: string;
  /** Masked until revealed; null for guests. */
  email: string | null;
  account: 'google' | 'guest';
  survey: {
    sex: string | null;
    age: number | null;
    heightCm: number | null;
    weightKg: number | null;
    activity: string | null;
    exerciseMinWeek: number | null;
    climate: string | null;
    wakeTime: string | null;
    sleepTime: string | null;
    starterPet: string | null;
  };
  /** Detailed logging is on until then (every request is logged). */
  debugUntil: string | null;
  activePet: string;
  pets: string[];
  droplets: number;
  streak: { current: number; best: number };
  friends: number;
  nudgesSent7d: number;
  reportsAgainst: number;
  openReports: number;
  devices: { appVersion: string | null; osVersion: string | null; lastSeenAt: string }[];
  last14Days: { day: string; ml: number; logs: number }[];
  totals: { logs: number; ml: number; firstLog: string | null; lastLog: string | null };
  notes: { id: string; text: string; createdAt: string; admin: string }[];
  history: { id: string; action: string; reason: string | null; at: string; admin: string | null }[];
  billing: Billing;
  notifications: { source: 'campaign' | 'message' | 'campaign_test'; campaignId: string | null; title: string | null; body: string | null; sentAt: string; openedAt: string | null }[];
}

interface Billing {
  entitlement: { premium: boolean; until: string | null; source: 'play' | 'promo' | null; plan: string | null; state: string | null; inTrial: boolean; autoRenew: boolean };
  subscriptions: { product_id: string; base_plan: string | null; state: string; expires_at: string | null; auto_renew: boolean; in_trial: boolean; latest_order_id: string | null; created_at: string }[];
  events: { id: string; event_type: string; received_at: string }[];
  promos: { id: string; expires_at: string; reason: string; created_at: string; revoked_at: string | null; granted_by: string | null }[];
  packs?: { product_id: string; order_id: string | null; droplets: number; refunded_at: string | null; created_at: string }[];
  payments?: { order_id: string; kind: 'subscription' | 'pack'; product_id: string; plan: string | null; amount_micros: number | null; currency: string | null; charged_at: string; refunded_at: string | null }[];
  /** Paid in total, refunds left out, per currency (micros). */
  paid?: Record<string, number>;
}

const PREMIUM_PRESETS: [number, string][] = [
  [7, '7 days'],
  [30, '1 month'],
  [90, '3 months'],
  [365, '1 year'],
  [3650, '10 years'],
];

function GrantPremium({ onGrant }: { onGrant: (days: number) => void }) {
  const [days, setDays] = useState('');
  const n = Number(days);
  return (
    <div className="space-y-2">
      <div className="flex flex-wrap gap-1.5">
        {PREMIUM_PRESETS.map(([d, label]) => (
          <Button key={d} onClick={() => onGrant(d)}>
            {label}
          </Button>
        ))}
      </div>
      <div className="flex gap-2">
        <input value={days} onChange={(e) => setDays(e.target.value.replace(/\D/g, ''))} placeholder="Days" className={`${inputClass} w-24`} aria-label="Days" />
        <Button disabled={!n || n > 3650} onClick={() => onGrant(n)}>
          Give {n || '…'} days
        </Button>
      </div>
    </div>
  );
}

/** Premium status, how they got it, and the payment trail. Refunds happen in Play Console. */
function PremiumCard({ billing, onGrant, onRevoke, onRecheck }: { billing: Billing; onGrant: (days: number) => void; onRevoke: () => void; onRecheck: () => void }) {
  const e = billing.entitlement;
  const activePromo = billing.promos.some((p) => !p.revoked_at && new Date(p.expires_at) > new Date());
  return (
    <Card>
      <div className="mb-2 flex items-center gap-2">
        <h2 className="font-medium">Premium</h2>
        {e.premium ? <Badge tone="green">{e.source === 'promo' ? 'Promo' : e.inTrial ? 'Free trial' : 'Subscribed'}</Badge> : <Badge>Free</Badge>}
      </div>
      {e.premium && (
        <>
          <Row label="Until">{formatDate(e.until)}</Row>
          {e.source === 'play' && (
            <>
              <Row label="Plan">{e.plan ?? '—'}</Row>
              <Row label="State">{e.state}</Row>
              <Row label="Renews">{e.autoRenew ? 'Yes' : 'No (canceled)'}</Row>
            </>
          )}
        </>
      )}
      {billing.subscriptions.length > 0 && (
        <>
          <h3 className="mt-4 mb-1 text-sm text-slate-600">Google Play subscriptions</h3>
          <ul className="space-y-1 text-xs">
            {billing.subscriptions.map((s, i) => (
              <li key={i} className="flex flex-wrap gap-2">
                <span className="font-mono">{s.base_plan ?? s.product_id}</span>
                <Badge tone={s.state === 'active' ? 'green' : s.state === 'grace' || s.state === 'on_hold' ? 'amber' : 'slate'}>{s.state}</Badge>
                <span className="text-slate-500">
                  since {formatDate(s.created_at)} · ends {formatDate(s.expires_at)}
                  {s.latest_order_id && ` · ${s.latest_order_id}`}
                </span>
              </li>
            ))}
          </ul>
        </>
      )}
      {!!billing.payments?.length && (
        <>
          <h3 className="mt-4 mb-1 text-sm text-slate-600">
            Payments
            {billing.paid && Object.keys(billing.paid).length > 0 && (
              <span className="ml-2 text-slate-900">
                {Object.entries(billing.paid)
                  .map(([c, v]) => formatMicros(v, c, 2))
                  .join(' + ')}{' '}
                in total
              </span>
            )}
          </h3>
          <ul className="space-y-1 text-xs">
            {billing.payments.map((p) => (
              <li key={p.order_id} className="flex flex-wrap gap-2">
                <span className="w-24 text-slate-500">{new Date(p.charged_at).toLocaleDateString()}</span>
                <span>{p.kind === 'pack' ? p.product_id : `Premium ${p.plan ?? ''}`}</span>
                <span className="tabular-nums">{formatMicros(p.amount_micros, p.currency, 2)}</span>
                {p.refunded_at && <Badge tone="red">refunded</Badge>}
                <span className="font-mono text-slate-500">{p.order_id}</span>
              </li>
            ))}
          </ul>
        </>
      )}
      {!!billing.packs?.length && (
        <>
          <h3 className="mt-4 mb-1 text-sm text-slate-600">Droplet packs</h3>
          <ul className="space-y-1 text-xs">
            {billing.packs.map((p, i) => (
              <li key={p.order_id ?? i} className="flex flex-wrap gap-2">
                <span className="font-mono">{p.product_id}</span>
                <span>+{p.droplets.toLocaleString()} Droplets</span>
                {p.refunded_at && <Badge tone="red">refunded</Badge>}
                <span className="text-slate-500">
                  {formatDate(p.created_at)}
                  {p.order_id && ` · ${p.order_id}`}
                </span>
              </li>
            ))}
          </ul>
        </>
      )}
      {billing.promos.length > 0 && (
        <>
          <h3 className="mt-4 mb-1 text-sm text-slate-600">Promo Premium</h3>
          <ul className="space-y-1 text-xs">
            {billing.promos.map((p) => (
              <li key={p.id} className="text-slate-700">
                Until {formatDate(p.expires_at)}: {p.reason}
                <span className="text-slate-500">
                  {' '}
                  ({p.granted_by ?? 'unknown'}
                  {p.revoked_at && `, taken back ${formatDate(p.revoked_at)}`})
                </span>
              </li>
            ))}
          </ul>
        </>
      )}
      {billing.events.length > 0 && (
        <details className="mt-4 text-xs">
          <summary className="cursor-pointer text-slate-600">Payment events ({billing.events.length})</summary>
          <ul className="mt-1 space-y-0.5">
            {billing.events.map((ev) => (
              <li key={ev.id} className="text-slate-600">
                <span className="font-mono">{ev.event_type}</span> · {formatDate(ev.received_at)}
              </li>
            ))}
          </ul>
        </details>
      )}
      <h3 className="mt-4 mb-2 text-sm text-slate-600">Give Premium (free, as a promo)</h3>
      <GrantPremium onGrant={onGrant} />
      <div className="mt-3 flex flex-wrap items-center gap-2">
        {billing.subscriptions.length > 0 && <Button onClick={onRecheck}>Re-check with Google Play</Button>}
        {activePromo && (
          <Button variant="ghost" onClick={onRevoke}>
            Take back promo
          </Button>
        )}
      </div>
      <p className="mt-2 text-xs text-slate-500">
        A promo never charges them. &quot;Re-check&quot; asks Google Play about their subscription right now (when they say they paid but have no Premium).
        To refund, use Play Console → Order management.
      </p>
    </Card>
  );
}

function GrantDroplets({ balance, onGrant, onTake }: { balance: number; onGrant: (amount: number) => void; onTake: (amount: number) => void }) {
  const [amount, setAmount] = useState('');
  const n = Number(amount);
  return (
    <div className="mt-3 flex flex-wrap gap-2">
      <input value={amount} onChange={(e) => setAmount(e.target.value.replace(/\D/g, ''))} placeholder="Droplets" className={`${inputClass} w-28`} />
      <Button disabled={!n || n > 5000} onClick={() => onGrant(n)}>
        Give
      </Button>
      <Button variant="ghost" disabled={!n || n > balance} onClick={() => onTake(n)}>
        Take back
      </Button>
    </div>
  );
}

const SOURCE_LABEL = { campaign: 'Campaign', message: 'Message', campaign_test: 'Test' } as const;

/** Send this person a notification, and what they were sent before (and whether they opened it). */
function Notifications({ user, onSent }: { user: UserDetail; onSent: () => void }) {
  const [writing, setWriting] = useState(false);
  const [sent, setSent] = useState<SentCampaign | null>(null);
  const phones = user.devices.length;
  return (
    <Card className="lg:col-span-2">
      <div className="mb-2 flex flex-wrap items-center gap-2">
        <h2 className="mr-auto font-medium">Notifications</h2>
        <span className="text-xs text-slate-500">
          {phones ? `🔔 Can get pushes on ${phones} phone${phones > 1 ? 's' : ''}` : 'No phone that gets pushes (notifications off, or the app is not installed)'}
        </span>
        {!writing && (
          <Button variant="primary" disabled={!phones || user.status !== 'active'} onClick={() => setWriting(true)}>
            Send a notification
          </Button>
        )}
      </div>
      {sent && !writing && (
        <p className={`mb-3 rounded-lg p-2 text-sm ${sent.sent ? 'bg-green-50 text-green-800' : 'bg-red-50 text-red-700'}`}>
          {sent.sent
            ? 'Delivered to their phone.'
            : sent.lastError
              ? `Not sent yet: ${sent.lastError}. It tries again every few minutes.`
              : 'Not delivered: their phone no longer gets pushes.'}
        </p>
      )}
      {writing && (
        <div className="mb-4 rounded-xl border border-slate-200 p-4">
          <NotifyForm
            target={{ kind: 'direct', userIds: [user.id], reachable: phones ? 1 : 0 }}
            onCancel={() => setWriting(false)}
            onSent={(c) => {
              setSent(c);
              setWriting(false);
              onSent();
            }}
          />
        </div>
      )}
      <ul className="divide-y divide-slate-100 text-sm">
        {user.notifications.length === 0 && <li className="py-2 text-slate-500">No campaigns or messages sent to them yet.</li>}
        {user.notifications.map((n, i) => (
          <li key={i} className="flex flex-wrap items-baseline gap-x-3 gap-y-1 py-2">
            <span className="w-36 shrink-0 text-xs text-slate-500 tabular-nums">{new Date(n.sentAt).toLocaleString()}</span>
            <Badge tone={n.source === 'message' ? 'blue' : n.source === 'campaign' ? 'green' : 'slate'}>{SOURCE_LABEL[n.source]}</Badge>
            <span className="text-slate-800">{n.title ?? '(deleted campaign)'}</span>
            {n.body && <span className="min-w-0 flex-1 truncate text-slate-500">{n.body}</span>}
            <span className="text-xs text-slate-500">{n.openedAt ? `opened ${new Date(n.openedAt).toLocaleString()}` : 'not opened'}</span>
          </li>
        ))}
      </ul>
    </Card>
  );
}

const KINDS: { key: string; label: string }[] = [
  { key: 'water', label: 'Water' },
  { key: 'day', label: 'Days' },
  { key: 'droplets', label: 'Droplets' },
  { key: 'buddy', label: 'Buddies' },
  { key: 'payment,billing', label: 'Payments' },
  { key: 'friends', label: 'Friends' },
  { key: 'notification', label: 'Notifications' },
  { key: 'error', label: 'Errors' },
  { key: 'support,account', label: 'Support' },
];

const kindTone: Record<string, 'slate' | 'green' | 'amber' | 'red' | 'blue'> = {
  water: 'blue',
  day: 'slate',
  droplets: 'blue',
  buddy: 'green',
  payment: 'green',
  billing: 'green',
  friends: 'slate',
  notification: 'blue',
  error: 'red',
  support: 'amber',
  account: 'slate',
};

interface ActivityItem {
  at: string;
  kind: string;
  title: string;
  detail: string | null;
}

/** Everything that happened on the account, newest first, to see what a user is talking about. */
function Activity({ userId }: { userId: string }) {
  const [kinds, setKinds] = useState<string[]>([]);
  const [items, setItems] = useState<ActivityItem[]>([]);
  const [next, setNext] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(
    async (before?: string) => {
      const params = new URLSearchParams({ ...(kinds.length ? { kinds: kinds.join(',') } : {}), ...(before ? { before } : {}) });
      try {
        const r = await adminFetch<{ items: ActivityItem[]; nextBefore: string | null }>(`/users/${userId}/activity?${params}`);
        setItems((old) => (before ? [...old, ...r.items] : r.items));
        setNext(r.nextBefore);
        setError(null);
      } catch (e) {
        setError(e instanceof Error ? e.message : 'Could not load');
      }
    },
    [userId, kinds],
  );
  useEffect(() => {
    load();
  }, [load]);

  const toggle = (k: string) => setKinds((ks) => (ks.includes(k) ? ks.filter((x) => x !== k) : [...ks, k]));

  return (
    <section className="mt-6">
      <div className="mb-2 flex flex-wrap items-center gap-2">
        <h2 className="mr-auto text-lg font-semibold text-slate-800">Activity</h2>
        {KINDS.map((k) => (
          <button
            key={k.key}
            onClick={() => toggle(k.key)}
            className={`rounded-full px-3 py-1 text-xs font-medium ${kinds.includes(k.key) ? 'bg-blue-600 text-white' : 'bg-slate-100 text-slate-700'}`}
          >
            {k.label}
          </button>
        ))}
      </div>
      <ErrorBox error={error} />
      <Card className="p-0">
        <ul className="divide-y divide-slate-100 text-sm">
          {items.length === 0 && <li className="px-5 py-3 text-slate-500">Nothing yet.</li>}
          {items.map((i, n) => (
            <li key={`${i.at}-${n}`} className="flex flex-wrap items-baseline gap-x-3 gap-y-1 px-5 py-2">
              <span className="w-36 shrink-0 text-xs text-slate-500 tabular-nums">{new Date(i.at).toLocaleString()}</span>
              <Badge tone={kindTone[i.kind] ?? 'slate'}>{i.kind}</Badge>
              <span className="text-slate-800">{i.title}</span>
              {i.detail && <span className="min-w-0 flex-1 text-slate-500">{i.detail}</span>}
            </li>
          ))}
        </ul>
      </Card>
      {next && (
        <div className="mt-3 text-center">
          <Button onClick={() => load(next)}>Load older</Button>
        </div>
      )}
    </section>
  );
}

/** This user's server logs: failed requests always, every request while detailed logging is on. */
function UserLogs({ userId, refreshKey }: { userId: string; refreshKey: string | null }) {
  const [logs, setLogs] = useState<LogEntry[]>([]);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    adminFetch<LogEntry[]>(`/users/${userId}/logs`)
      .then((l) => {
        setLogs(l);
        setError(null);
      })
      .catch((e) => setError(e instanceof Error ? e.message : 'Could not load'));
  }, [userId, refreshKey]);
  return (
    <section className="mt-6">
      <h2 className="mb-2 text-lg font-semibold text-slate-800">Server logs</h2>
      <ErrorBox error={error} />
      <LogList logs={logs} showUser={false} empty="No failed requests from this user in the last 30 days." />
    </section>
  );
}

const SEX: Record<string, string> = { FEMALE: 'Female', MALE: 'Male', OTHER: 'Other' };
const ACTIVITY: Record<string, string> = { LOW: 'Mostly sitting', MODERATE: 'On their feet', HIGH: 'Physical work' };
const CLIMATE: Record<string, string> = { COOL: 'Cool', TEMPERATE: 'Mild', HOT: 'Hot', VERY_HOT: 'Very hot' };

const tone = (s: string) => (s === 'active' ? 'green' : s === 'suspended' ? 'amber' : 'red') as 'green' | 'amber' | 'red';

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex justify-between gap-4 py-1.5 text-sm">
      <span className="text-slate-500">{label}</span>
      <span className="text-right text-slate-900">{children}</span>
    </div>
  );
}

export default function UserDetailPage() {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const { state } = useAuth();
  const role = state.status === 'signed-in' ? state.admin.role : null;
  const { data: u, error, setData } = useLoad(() => adminFetch<UserDetail>(`/users/${id}`), [id]);
  const [revealed, setRevealed] = useState<{ name: string | null; city: string | null; email: string | null; firebaseUid: string } | null>(null);
  const [note, setNote] = useState('');
  const [actionError, setActionError] = useState<string | null>(null);
  const { ask, dialog } = useReasonPrompt();

  async function run<T>(fn: () => Promise<T>) {
    try {
      const result = await fn();
      setActionError(null);
      return result;
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Something went wrong');
      return null;
    }
  }

  async function act(action: string, title: string, detail: string, danger = false, amount?: number) {
    const reason = await ask(title, { detail, danger });
    if (!reason) return;
    const result = await run(() =>
      adminFetch<UserDetail | { deleted: true }>(`/users/${id}/actions`, { method: 'POST', body: JSON.stringify({ action, reason, amount }) }),
    );
    if (!result) return;
    if ('deleted' in result) router.push('/users');
    else setData(result);
  }

  async function reveal() {
    const reason = await ask('Show personal details?', { detail: 'Only when you need them, for example to answer a support ticket.' });
    if (!reason) return;
    const r = await run(() => adminFetch<typeof revealed>(`/users/${id}/reveal`, { method: 'POST', body: JSON.stringify({ reason }) }));
    if (r) {
      setRevealed(r);
      const fresh = await run(() => adminFetch<UserDetail>(`/users/${id}`));
      if (fresh) setData(fresh);
    }
  }

  async function addNote(e: React.FormEvent) {
    e.preventDefault();
    const r = await run(() => adminFetch<UserDetail>(`/users/${id}/notes`, { method: 'POST', body: JSON.stringify({ text: note }) }));
    if (r) {
      setData(r);
      setNote('');
    }
  }

  const maxMl = Math.max(1, ...(u?.last14Days.map((d) => d.ml) ?? []));

  return (
    <div className="max-w-5xl">
      <Link href="/users" className="text-sm text-blue-700 hover:underline">
        ← Users
      </Link>
      <ErrorBox error={error ?? actionError} />
      {!u && !error && <p className="mt-4 text-slate-500">Loading…</p>}
      {u && (
        <>
          <div className="mt-2 mb-6 flex flex-wrap items-center gap-3">
            <h1 className="text-2xl font-semibold text-slate-900">{revealed?.name ?? u.name ?? 'No name'}</h1>
            <Badge tone={tone(u.status)}>{u.status}</Badge>
            {u.debugUntil && <Badge tone="blue">detailed logging until {new Date(u.debugUntil).toLocaleString()}</Badge>}
            <span className="font-mono text-xs text-slate-500">{u.id}</span>
          </div>
          <div className="grid gap-4 lg:grid-cols-2">
            <Card>
              <h2 className="mb-2 font-medium">Profile</h2>
              <Row label="Account">{u.account === 'google' ? `Google: ${revealed?.email ?? u.email}` : 'Guest (no account)'}</Row>
              <Row label="City">{revealed?.city ?? u.city ?? '—'}</Row>
              {revealed && <Row label="Firebase UID"><span className="font-mono text-xs">{revealed.firebaseUid}</span></Row>}
              <Row label="Country">
                {countryLabel(u.country)}{' '}
                <span className="text-xs text-slate-500">{u.countryChosen ? '(picked in the app)' : '(guessed from the phone)'}</span>
              </Row>
              <Row label="Time zone">{u.tz}</Row>
              <Row label="Joined">{formatDate(u.createdAt)}</Row>
              <Row label="Last opened the app">{formatDate(u.lastSeenAt)}</Row>
              <Row label="App version">{u.appVersion ?? '—'}</Row>
              <Row label="Peeking pet">{u.overlayMode}</Row>
              <h3 className="mt-4 mb-1 text-sm text-slate-600">Sign-up answers</h3>
              <Row label="Sex, age">{[SEX[u.survey.sex ?? ''] ?? null, u.survey.age != null ? `${u.survey.age} years` : null].filter(Boolean).join(', ') || '—'}</Row>
              <Row label="Height, weight">{[u.survey.heightCm ? `${Math.round(u.survey.heightCm)} cm` : null, u.survey.weightKg ? `${u.survey.weightKg} kg` : null].filter(Boolean).join(', ') || '—'}</Row>
              <Row label="Usual day">{ACTIVITY[u.survey.activity ?? ''] ?? '—'}</Row>
              <Row label="Exercise">{u.survey.exerciseMinWeek ? `${u.survey.exerciseMinWeek} min a week` : 'None'}</Row>
              <Row label="Climate">{CLIMATE[u.survey.climate ?? ''] ?? '—'}</Row>
              <Row label="Awake">{u.survey.wakeTime && u.survey.sleepTime ? `${u.survey.wakeTime} to ${u.survey.sleepTime}` : '—'}</Row>
              <Row label="Daily goal">{u.goalMl ? `${(u.goalMl / 1000).toFixed(2).replace(/0$/, '')} L` : '—'}</Row>
              <Row label="First buddy">{u.survey.starterPet ?? '—'}</Row>
              <Row label="Devices">{u.devices.length ? u.devices.map((d) => `${d.appVersion ?? '?'} on ${d.osVersion ?? '?'}`).join(', ') : '—'}</Row>
              {!revealed && (
                <Button className="mt-3" onClick={reveal}>
                  Reveal personal details
                </Button>
              )}
            </Card>
            <Card>
              <h2 className="mb-2 font-medium">Water</h2>
              <Row label="Drinks logged">{u.totals.logs.toLocaleString()}</Row>
              <Row label="Total">{(u.totals.ml / 1000).toLocaleString()} L</Row>
              <Row label="First / last drink">
                {formatDate(u.totals.firstLog)} / {formatDate(u.totals.lastLog)}
              </Row>
              <h3 className="mt-4 mb-2 text-sm text-slate-600">Last 14 days (their time zone)</h3>
              {u.last14Days.length === 0 && <p className="text-sm text-slate-500">No drinks in the last 14 days.</p>}
              <ul className="space-y-1">
                {u.last14Days.map((d) => (
                  <li key={d.day} className="flex items-center gap-2 text-xs">
                    <span className="w-20 text-slate-500">{d.day}</span>
                    <span className="h-2 rounded-full bg-blue-600" style={{ width: `${(d.ml / maxMl) * 60}%` }} />
                    <span className="tabular-nums text-slate-700">
                      {d.ml.toLocaleString()} ml · {d.logs}
                    </span>
                  </li>
                ))}
              </ul>
            </Card>
            <Card>
              <h2 className="mb-2 font-medium">Buddies & friends</h2>
              <Row label="Droplets">{u.droplets.toLocaleString()}</Row>
              <Row label="Streak (now / best)">
                {u.streak.current} / {u.streak.best} days
              </Row>
              <Row label="In their pond">{u.activePet}</Row>
              <Row label="Buddies">{u.pets.join(', ')}</Row>
              <Row label="Friends">{u.friends}</Row>
              <Row label="Nudges sent (7 days)">{u.nudgesSent7d}</Row>
              <Row label="Reports about them">
                {u.reportsAgainst}
                {u.openReports > 0 && (
                  <Link href="/moderation" className="ml-2 text-blue-700 hover:underline">
                    {u.openReports} open
                  </Link>
                )}
              </Row>
              <GrantDroplets
                balance={u.droplets}
                onGrant={(amount) => act('grant-droplets', `Give ${amount} Droplets?`, 'They show up in their Collection straight away.', false, amount)}
                onTake={(amount) => act('take-droplets', `Take back ${amount} Droplets?`, 'For example ones given by mistake. Their balance never goes below zero.', false, amount)}
              />
            </Card>
            <PremiumCard
              billing={u.billing}
              onGrant={(days) => act('grant-premium', `Give ${days} days of Premium?`, 'Free, for example to make up for a problem. If they also subscribe, Premium lasts until the later end date.', false, days)}
              onRevoke={() => act('revoke-premium', 'Take back their promo Premium?', 'Their Play subscription, if any, is not affected.')}
              onRecheck={() => act('recheck-premium', 'Re-check with Google Play?', 'Asks Play about their subscriptions now and updates Premium to match.')}
            />
            <Card>
              <h2 className="mb-3 font-medium">Actions</h2>
              <div className="flex flex-wrap gap-2">
                {u.status === 'active' ? (
                  <Button onClick={() => act('suspend', 'Suspend this account?', 'The app stops syncing and social features are blocked until you unsuspend.')}>Suspend</Button>
                ) : (
                  <Button onClick={() => act('unsuspend', 'Unsuspend this account?', 'Everything works again for them.')}>Unsuspend</Button>
                )}
                <Button onClick={() => act('force-logout', 'Sign them out everywhere?', 'Their session ends within an hour. Anonymous accounts start fresh after this.')}>
                  Force logout
                </Button>
                <Button onClick={() => act('clear-name', 'Clear their name?', 'Friends see "A friend" until they pick a new one.')}>Clear name</Button>
                {u.debugUntil ? (
                  <Button onClick={() => act('debug-off', 'Turn detailed logging off?', 'Only failed requests are logged again.')}>Turn detailed logging off</Button>
                ) : (
                  <Button
                    onClick={() =>
                      act('debug-on', 'Log every request from them for 24 hours?', 'To see exactly what their app does while you help them. Shows under Server logs below.', false, 24)
                    }
                  >
                    Detailed logging (24 h)
                  </Button>
                )}
                {(role === 'owner' || role === 'admin') && (
                  <Button variant="danger" onClick={() => act('delete', 'Delete this account and all its data?', 'This cannot be undone.', true)}>
                    Delete account
                  </Button>
                )}
              </div>
            </Card>
            <Notifications user={u} onSent={async () => setData(await adminFetch<UserDetail>(`/users/${id}`))} />
            <Card>
              <h2 className="mb-3 font-medium">Support notes</h2>
              <form onSubmit={addNote} className="mb-3 flex gap-2">
                <input value={note} onChange={(e) => setNote(e.target.value)} placeholder="Add a note…" className={inputClass} />
                <Button type="submit" disabled={!note.trim()}>
                  Add
                </Button>
              </form>
              <ul className="space-y-2 text-sm">
                {u.notes.map((n) => (
                  <li key={n.id}>
                    <p className="text-slate-800">{n.text}</p>
                    <p className="text-xs text-slate-500">
                      {n.admin} · {formatDate(n.createdAt)}
                    </p>
                  </li>
                ))}
              </ul>
            </Card>
          </div>
          <section className="mt-6">
            <h2 className="mb-2 text-lg font-semibold text-slate-800">History</h2>
            <Card className="p-0">
              <ul className="divide-y divide-slate-100 text-sm">
                {u.history.length === 0 && <li className="px-5 py-3 text-slate-500">No admin actions yet.</li>}
                {u.history.map((h) => (
                  <li key={h.id} className="flex flex-wrap gap-3 px-5 py-2">
                    <span className="font-mono text-xs text-slate-700">{h.action}</span>
                    <span className="flex-1 text-slate-600">{h.reason}</span>
                    <span className="text-xs text-slate-500">
                      {h.admin} · {formatDate(h.at)}
                    </span>
                  </li>
                ))}
              </ul>
            </Card>
          </section>
          <Activity userId={u.id} />
          <UserLogs userId={u.id} refreshKey={u.debugUntil} />
        </>
      )}
      {dialog}
    </div>
  );
}
