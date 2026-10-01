'use client';

import Link from 'next/link';
import { useParams, useRouter } from 'next/navigation';
import { useState } from 'react';
import { Badge, Button, Card, ErrorBox, formatDate, inputClass, useLoad, useReasonPrompt } from '@/components/ui';
import { adminFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';

interface UserDetail {
  id: string;
  name: string | null;
  city: string | null;
  country: string | null;
  tz: string;
  status: string;
  createdAt: string;
  lastSeenAt: string | null;
  appVersion: number | null;
  goalMl: number | null;
  overlayMode: string;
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
}

interface Billing {
  entitlement: { premium: boolean; until: string | null; source: 'play' | 'promo' | null; plan: string | null; state: string | null; inTrial: boolean; autoRenew: boolean };
  subscriptions: { product_id: string; base_plan: string | null; state: string; expires_at: string | null; auto_renew: boolean; in_trial: boolean; latest_order_id: string | null; created_at: string }[];
  events: { id: string; event_type: string; received_at: string }[];
  promos: { id: string; expires_at: string; reason: string; created_at: string; revoked_at: string | null; granted_by: string | null }[];
  packs?: { product_id: string; order_id: string | null; droplets: number; refunded_at: string | null; created_at: string }[];
}

function GrantPremium({ onGrant }: { onGrant: (days: number) => void }) {
  const [days, setDays] = useState('30');
  const n = Number(days);
  return (
    <div className="flex gap-2">
      <input value={days} onChange={(e) => setDays(e.target.value.replace(/\D/g, ''))} className={`${inputClass} w-20`} aria-label="Days" />
      <Button disabled={!n || n > 366} onClick={() => onGrant(n)}>
        Give Premium for {n || '…'} days
      </Button>
    </div>
  );
}

/** Premium status, how they got it, and the payment trail. Refunds happen in Play Console. */
function PremiumCard({ billing, onGrant, onRevoke }: { billing: Billing; onGrant: (days: number) => void; onRevoke: () => void }) {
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
      <div className="mt-4 flex flex-wrap items-center gap-2">
        <GrantPremium onGrant={onGrant} />
        {activePromo && (
          <Button variant="ghost" onClick={onRevoke}>
            Take back promo
          </Button>
        )}
      </div>
      <p className="mt-2 text-xs text-slate-500">A promo never charges them. To refund a Play subscription, use Play Console → Order management.</p>
    </Card>
  );
}

function GrantDroplets({ onGrant }: { onGrant: (amount: number) => void }) {
  const [amount, setAmount] = useState('');
  const n = Number(amount);
  return (
    <div className="mt-3 flex gap-2">
      <input value={amount} onChange={(e) => setAmount(e.target.value.replace(/\D/g, ''))} placeholder="Droplets" className={`${inputClass} w-28`} />
      <Button disabled={!n || n > 5000} onClick={() => onGrant(n)}>
        Grant Droplets
      </Button>
    </div>
  );
}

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
  const [revealed, setRevealed] = useState<{ name: string | null; city: string | null; firebaseUid: string } | null>(null);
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
            <span className="font-mono text-xs text-slate-500">{u.id}</span>
          </div>
          <div className="grid gap-4 lg:grid-cols-2">
            <Card>
              <h2 className="mb-2 font-medium">Profile</h2>
              <Row label="City">{revealed?.city ?? u.city ?? '—'}</Row>
              {revealed && <Row label="Firebase UID"><span className="font-mono text-xs">{revealed.firebaseUid}</span></Row>}
              <Row label="Country">{u.country ?? '—'}</Row>
              <Row label="Time zone">{u.tz}</Row>
              <Row label="Joined">{formatDate(u.createdAt)}</Row>
              <Row label="Last opened the app">{formatDate(u.lastSeenAt)}</Row>
              <Row label="App version">{u.appVersion ?? '—'}</Row>
              <Row label="Peeking pet">{u.overlayMode}</Row>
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
              <GrantDroplets onGrant={(amount) => act('grant-droplets', `Give ${amount} Droplets?`, 'They show up in their Collection straight away.', false, amount)} />
            </Card>
            <PremiumCard
              billing={u.billing}
              onGrant={(days) => act('grant-premium', `Give ${days} days of Premium?`, 'Free, for example to make up for a problem. If they also subscribe, Premium lasts until the later end date.', false, days)}
              onRevoke={() => act('revoke-premium', 'Take back their promo Premium?', 'Their Play subscription, if any, is not affected.')}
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
                {(role === 'owner' || role === 'admin') && (
                  <Button variant="danger" onClick={() => act('delete', 'Delete this account and all its data?', 'This cannot be undone.', true)}>
                    Delete account
                  </Button>
                )}
              </div>
            </Card>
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
        </>
      )}
      {dialog}
    </div>
  );
}
