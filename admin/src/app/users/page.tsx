'use client';

import Link from 'next/link';
import { useEffect, useMemo, useState } from 'react';
import { countryLabel, NotifyDialog, NotifyForm, type Audience, type SentCampaign } from '@/components/notify';
import { Badge, Button, Card, ErrorBox, formatDate, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';
import { formatMicros } from '@/lib/money';

interface UserRow {
  id: string;
  name: string | null;
  /** Masked; null for guests. */
  email: string | null;
  account: 'google' | 'guest';
  goalMl: number | null;
  country: string | null;
  status: string;
  createdAt: string;
  lastSeenAt: string | null;
  appVersion: number | null;
  logs: number;
  water7d: number;
  phones: number;
  premium: boolean;
}

interface Page {
  total: number;
  offset: number;
  limit: number;
  users: UserRow[];
}

interface CountryRow {
  country: string;
  users: number;
  new30d: number;
  opened7d: number;
  active7d: number;
  avgMl: number | null;
  goalPct: number | null;
  premium: number;
  reachable: number;
  suspended: number;
  payers: number;
  revenue: Record<string, number>;
}

interface Filters {
  q: string;
  countries: string;
  status: string;
  premium: string;
  active: string;
  away: string;
  joined: string;
  push: string;
  account: string;
  minVersion: string;
  sort: string;
}

const EMPTY: Filters = { q: '', countries: '', status: '', premium: '', active: '', away: '', joined: '', push: '', account: '', minVersion: '', sort: 'newest' };
const DIRECT_LIMIT = 100;

const statusTone = (s: string) => (s === 'active' ? 'green' : s === 'suspended' ? 'amber' : 'red') as 'green' | 'amber' | 'red';
const select = 'rounded-lg border border-slate-300 px-3 py-1.5 text-sm';

/** The filters a campaign audience understands (search text and status aren't used for sending). */
function toAudience(f: Filters): Audience {
  return {
    countries: f.countries ? [f.countries] : undefined,
    premium: (f.premium || undefined) as Audience['premium'],
    activeWithinDays: f.active ? Number(f.active) : undefined,
    inactiveForDays: f.away ? Number(f.away) : undefined,
    joinedWithinDays: f.joined ? Number(f.joined) : undefined,
    minAppVersion: f.minVersion ? Number(f.minVersion) : undefined,
  };
}

function describe(f: Filters) {
  const parts: string[] = [];
  if (f.countries) parts.push(countryLabel(f.countries));
  if (f.premium) parts.push(f.premium === 'premium' ? 'Premium' : 'free users');
  if (f.active) parts.push(`drank water in the last ${f.active} days`);
  if (f.away) parts.push(`away ${f.away}+ days`);
  if (f.joined) parts.push(`joined in the last ${f.joined} days`);
  if (f.minVersion) parts.push(`app ${f.minVersion}+`);
  return parts.length ? parts.join(', ') : 'everyone';
}

export default function UsersPage() {
  const { state } = useAuth();
  const role = state.status === 'signed-in' ? state.admin.role : null;
  const canCampaign = role === 'owner' || role === 'admin';
  const [draft, setDraft] = useState<Filters>(EMPTY);
  const [filters, setFilters] = useState<Filters>(EMPTY);
  const [page, setPage] = useState<Page | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [selected, setSelected] = useState<Map<string, UserRow>>(new Map());
  const [notify, setNotify] = useState<'selected' | 'matching' | null>(null);
  const [result, setResult] = useState<SentCampaign | null>(null);
  const { data: countries } = useLoad(() => adminFetch<CountryRow[]>('/users/countries'));

  const query = useMemo(() => {
    const p = new URLSearchParams();
    for (const [k, v] of Object.entries(filters)) if (v) p.set(k, v.trim());
    return p;
  }, [filters]);

  useEffect(() => {
    adminFetch<Page>(`/users?${query}`)
      .then((p) => {
        setPage(p);
        setError(null);
      })
      .catch((e) => setError(e instanceof Error ? e.message : 'Could not load'));
  }, [query]);

  async function loadMore() {
    if (!page) return;
    try {
      const next = await adminFetch<Page>(`/users?${query}&offset=${page.users.length}`);
      setPage({ ...next, users: [...page.users, ...next.users] });
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not load');
    }
  }

  const apply = (f: Filters) => {
    setDraft(f);
    setFilters(f);
  };
  const set = (k: keyof Filters, v: string) => apply({ ...draft, [k]: v });

  const toggle = (u: UserRow) =>
    setSelected((s) => {
      const next = new Map(s);
      if (next.has(u.id)) next.delete(u.id);
      else if (next.size < DIRECT_LIMIT) next.set(u.id, u);
      return next;
    });
  const allOnPage = !!page?.users.length && page.users.every((u) => selected.has(u.id));
  const togglePage = () =>
    setSelected((s) => {
      const next = new Map(s);
      if (allOnPage) page?.users.forEach((u) => next.delete(u.id));
      else page?.users.forEach((u) => next.size < DIRECT_LIMIT && next.set(u.id, u));
      return next;
    });
  const filtered = Object.entries(filters).some(([k, v]) => k !== 'sort' && v);
  const textOnly = !!(filters.q || filters.status || filters.push || filters.account);

  return (
    <div className="max-w-7xl">
      <PageHeader title="Users">
        Filter people, see them country by country, and send notifications: to one person (from their page), to people you tick, or
        to everyone matching your filters. Names are masked; open a user and choose Reveal (with a reason) when you need them.
      </PageHeader>

      <Countries rows={countries} active={filters.countries} onPick={(c) => set('countries', c === filters.countries ? '' : c)} />

      <Card className="mb-4">
        <form
          className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5"
          onSubmit={(e) => {
            e.preventDefault();
            apply(draft);
          }}
        >
          <input
            value={draft.q}
            onChange={(e) => setDraft({ ...draft, q: e.target.value })}
            placeholder="User ID, Support ID, name or Play order (GPA.…)"
            className={`${inputClass} sm:col-span-2`}
          />
          <select value={draft.countries} onChange={(e) => set('countries', e.target.value)} className={select}>
            <option value="">All countries</option>
            {countries?.filter((c) => c.country !== '??').map((c) => (
              <option key={c.country} value={c.country}>
                {countryLabel(c.country)} ({c.users})
              </option>
            ))}
          </select>
          <select value={draft.status} onChange={(e) => set('status', e.target.value)} className={select}>
            <option value="">Any status</option>
            <option value="active">Active accounts</option>
            <option value="suspended">Suspended</option>
          </select>
          <select value={draft.premium} onChange={(e) => set('premium', e.target.value)} className={select}>
            <option value="">Premium or free</option>
            <option value="premium">Premium</option>
            <option value="free">Free</option>
          </select>
          <select value={draft.active} onChange={(e) => set('active', e.target.value)} className={select}>
            <option value="">Drank water: any time</option>
            <option value="1">Drank water today or yesterday</option>
            <option value="7">Drank water in the last 7 days</option>
            <option value="30">Drank water in the last 30 days</option>
          </select>
          <select value={draft.away} onChange={(e) => set('away', e.target.value)} className={select}>
            <option value="">Last opened: any time</option>
            <option value="3">Away 3+ days</option>
            <option value="7">Away 7+ days</option>
            <option value="14">Away 14+ days</option>
            <option value="30">Away 30+ days</option>
          </select>
          <select value={draft.joined} onChange={(e) => set('joined', e.target.value)} className={select}>
            <option value="">Joined: any time</option>
            <option value="1">Joined today</option>
            <option value="7">Joined in the last 7 days</option>
            <option value="30">Joined in the last 30 days</option>
            <option value="90">Joined in the last 90 days</option>
          </select>
          <select value={draft.account} onChange={(e) => set('account', e.target.value)} className={select}>
            <option value="">Account: any</option>
            <option value="google">Signed up with Google</option>
            <option value="guest">Guests</option>
          </select>
          <select value={draft.push} onChange={(e) => set('push', e.target.value)} className={select}>
            <option value="">Pushes: any</option>
            <option value="yes">Can get pushes</option>
            <option value="no">Can&apos;t get pushes</option>
          </select>
          <select value={draft.sort} onChange={(e) => set('sort', e.target.value)} className={select}>
            <option value="newest">Newest first</option>
            <option value="seen">Recently opened first</option>
            <option value="oldest">Oldest first</option>
          </select>
          <div className="flex gap-2 lg:col-span-1">
            <input
              value={draft.minVersion}
              onChange={(e) => setDraft({ ...draft, minVersion: e.target.value.replace(/\D/g, '') })}
              placeholder="App version ≥"
              className={inputClass}
            />
          </div>
          <div className="flex gap-2 sm:col-span-2 lg:col-span-5">
            <Button type="submit" variant="primary">
              Search
            </Button>
            {filtered && (
              <Button type="button" variant="ghost" onClick={() => apply(EMPTY)}>
                Clear filters
              </Button>
            )}
          </div>
        </form>
      </Card>

      <ErrorBox error={error} />
      {result?.lastError && (
        <p className="mb-4 rounded-lg bg-red-50 p-3 text-sm text-red-700">
          Not sent yet: {result.lastError}. It tries again every few minutes (see Campaigns).
        </p>
      )}
      {result && !result.lastError && (
        <p className="mb-4 rounded-lg bg-green-50 p-3 text-sm text-green-800">
          {result.status === 'sending' ? 'Sending… ' : 'Sent. '}
          {result.sent.toLocaleString()} delivered{result.skipped ? `, ${result.skipped} skipped (no phone that gets pushes${result.kind === 'campaign' ? ', or at the weekly limit' : ''})` : ''}
          {result.failed ? `, ${result.failed} uninstalled` : ''}. See it under{' '}
          <Link href="/campaigns" className="font-medium underline">
            Campaigns
          </Link>
          .
        </p>
      )}

      <div className="mb-2 flex flex-wrap items-center gap-2">
        <p className="mr-auto text-sm text-slate-700">
          {page ? (
            <>
              <span className="font-semibold">{page.total.toLocaleString()}</span> {page.total === 1 ? 'user' : 'users'}
              {filtered && <> matching {describe(filters)}</>}
            </>
          ) : (
            'Loading…'
          )}
        </p>
        {selected.size > 0 && (
          <>
            <span className="text-sm text-slate-600">{selected.size} selected</span>
            <Button variant="ghost" onClick={() => setSelected(new Map())}>
              Clear
            </Button>
            <Button variant="primary" onClick={() => setNotify('selected')}>
              Notify selected
            </Button>
          </>
        )}
        {canCampaign && page && page.total > 0 && (
          <Button onClick={() => setNotify('matching')} title={textOnly ? 'Search text, status and the push filter are not used for sending' : undefined}>
            Notify all {filtered ? 'matching' : 'users'}
          </Button>
        )}
      </div>

      <Card className="overflow-x-auto p-0">
        <table className="w-full text-sm">
          <thead className="bg-slate-50 text-left text-xs text-slate-500">
            <tr>
              <th className="w-8 px-3 py-2">
                <input type="checkbox" checked={allOnPage} onChange={togglePage} aria-label="Select everyone on this page" />
              </th>
              <th className="px-3 py-2 font-medium">User</th>
              <th className="px-3 py-2 font-medium">Country</th>
              <th className="px-3 py-2 font-medium">Status</th>
              <th className="px-3 py-2 text-right font-medium">Water, 7 days</th>
              <th className="px-3 py-2 text-center font-medium">Pushes</th>
              <th className="px-3 py-2 font-medium">App</th>
              <th className="px-3 py-2 font-medium">Joined</th>
              <th className="px-3 py-2 font-medium">Last opened</th>
            </tr>
          </thead>
          <tbody>
            {page?.users.map((u) => (
              <tr key={u.id} className={`border-t border-slate-100 hover:bg-slate-50 ${selected.has(u.id) ? 'bg-blue-50' : ''}`}>
                <td className="px-3 py-2">
                  <input type="checkbox" checked={selected.has(u.id)} onChange={() => toggle(u)} aria-label="Select" />
                </td>
                <td className="px-3 py-2">
                  <Link href={`/users/${u.id}`} className="text-blue-700 hover:underline">
                    {u.name ?? 'No name'}
                  </Link>
                  {u.premium && (
                    <span className="ml-2">
                      <Badge tone="amber">Premium</Badge>
                    </span>
                  )}
                  <div className="text-xs text-slate-600">{u.email ?? <span className="text-slate-400">Guest</span>}</div>
                  <div className="font-mono text-[11px] text-slate-500">{u.id}</div>
                </td>
                <td className="px-3 py-2 whitespace-nowrap">{countryLabel(u.country)}</td>
                <td className="px-3 py-2">
                  <Badge tone={statusTone(u.status)}>{u.status}</Badge>
                </td>
                <td className="px-3 py-2 text-right tabular-nums">{u.water7d ? `${(u.water7d / 1000).toFixed(1)} L` : '—'}</td>
                <td className="px-3 py-2 text-center" title={u.phones ? `${u.phones} phone${u.phones > 1 ? 's' : ''}` : 'No phone that gets pushes'}>
                  {u.phones ? '🔔' : <span className="text-slate-300">—</span>}
                </td>
                <td className="px-3 py-2">{u.appVersion ?? '—'}</td>
                <td className="px-3 py-2 whitespace-nowrap text-slate-600">{formatDate(u.createdAt)}</td>
                <td className="px-3 py-2 whitespace-nowrap text-slate-600">{formatDate(u.lastSeenAt)}</td>
              </tr>
            ))}
            {page?.users.length === 0 && (
              <tr>
                <td colSpan={9} className="px-4 py-6 text-center text-slate-500">
                  No users match.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </Card>
      {page && page.users.length < page.total && (
        <div className="mt-3 text-center">
          <Button onClick={loadMore}>
            Show more ({page.users.length} of {page.total.toLocaleString()})
          </Button>
        </div>
      )}
      {selected.size >= DIRECT_LIMIT && <p className="mt-2 text-xs text-slate-500">You can pick up to {DIRECT_LIMIT} people; for more, use Notify all matching.</p>}

      {notify === 'selected' && (
        <NotifyDialog title={`Notify ${selected.size} selected ${selected.size === 1 ? 'person' : 'people'}`} onClose={() => setNotify(null)}>
          <NotifyForm
            target={{ kind: 'direct', userIds: [...selected.keys()], reachable: [...selected.values()].filter((u) => u.phones > 0).length }}
            onCancel={() => setNotify(null)}
            onSent={(c) => {
              setResult(c);
              setNotify(null);
              setSelected(new Map());
            }}
          />
        </NotifyDialog>
      )}
      {notify === 'matching' && (
        <NotifyDialog title={`Notify ${describe(filters)}`} onClose={() => setNotify(null)}>
          {textOnly && (
            <p className="mb-3 rounded-lg bg-amber-50 p-3 text-sm text-amber-800">
              Search text, status and the pushes filter aren&apos;t used for sending: it goes to every active account matching the other filters
              ({describe(filters)}), at most 2 campaigns a week each.
            </p>
          )}
          <NotifyForm
            target={{ kind: 'audience', audience: toAudience(filters), label: describe(filters) }}
            onCancel={() => setNotify(null)}
            onSent={(c) => {
              setResult(c);
              setNotify(null);
            }}
          />
        </NotifyDialog>
      )}
    </div>
  );
}

/** Users per country; clicking a row filters the list by it. */
function Countries({ rows, active, onPick }: { rows: CountryRow[] | null; active: string; onPick: (code: string) => void }) {
  const [open, setOpen] = useState(true);
  if (!rows) return null;
  const total = rows.reduce((n, r) => n + r.users, 0) || 1;
  return (
    <section className="mb-4">
      <button onClick={() => setOpen((o) => !o)} className="mb-2 flex items-center gap-2 text-lg font-semibold text-slate-800">
        <span className="text-sm text-slate-500">{open ? '▾' : '▸'}</span> By country
      </button>
      {open && (
        <Card className="overflow-x-auto p-0">
          <table className="w-full text-sm whitespace-nowrap tabular-nums">
            <thead className="bg-slate-50 text-left text-xs text-slate-500">
              <tr>
                <th className="px-3 py-2 font-medium">Country</th>
                <th className="px-3 py-2 font-medium">Users</th>
                <th className="px-3 py-2 text-right font-medium">New, 30 days</th>
                <th className="px-3 py-2 text-right font-medium">Opened app, 7 days</th>
                <th className="px-3 py-2 text-right font-medium">Drank water, 7 days</th>
                <th className="px-3 py-2 text-right font-medium">Average a day</th>
                <th className="px-3 py-2 text-right font-medium">Goal days</th>
                <th className="px-3 py-2 text-right font-medium">Premium</th>
                <th className="px-3 py-2 text-right font-medium">Can get pushes</th>
                <th className="px-3 py-2 text-right font-medium">Paid</th>
              </tr>
            </thead>
            <tbody>
              {rows.length === 0 && (
                <tr>
                  <td colSpan={10} className="px-3 py-3 text-slate-500">
                    No users yet.
                  </td>
                </tr>
              )}
              {rows.map((r) => (
                <tr
                  key={r.country}
                  onClick={() => r.country !== '??' && onPick(r.country)}
                  className={`border-t border-slate-100 ${r.country !== '??' ? 'cursor-pointer hover:bg-slate-50' : ''} ${active === r.country ? 'bg-blue-50' : ''}`}
                  title={r.country !== '??' ? 'Show these users' : undefined}
                >
                  <td className="px-3 py-2 font-medium">{countryLabel(r.country)}</td>
                  <td className="px-3 py-2">
                    <div className="flex items-center gap-2">
                      <span className="w-12 text-right">{r.users.toLocaleString()}</span>
                      <span className="h-2 rounded-full bg-blue-600" style={{ width: `${Math.max(2, (r.users / total) * 120)}px` }} />
                      <span className="text-xs text-slate-500">{Math.round((r.users / total) * 100)}%</span>
                    </div>
                  </td>
                  <td className="px-3 py-2 text-right">{r.new30d.toLocaleString()}</td>
                  <td className="px-3 py-2 text-right">{r.opened7d.toLocaleString()}</td>
                  <td className="px-3 py-2 text-right">{r.active7d.toLocaleString()}</td>
                  <td className="px-3 py-2 text-right">{r.avgMl != null ? `${(r.avgMl / 1000).toFixed(1)} L` : '—'}</td>
                  <td className="px-3 py-2 text-right">{r.goalPct != null ? `${r.goalPct}%` : '—'}</td>
                  <td className="px-3 py-2 text-right">{r.premium.toLocaleString()}</td>
                  <td className="px-3 py-2 text-right">{r.reachable.toLocaleString()}</td>
                  <td className="px-3 py-2 text-right">
                    {Object.keys(r.revenue).length
                      ? Object.entries(r.revenue)
                          .map(([c, v]) => formatMicros(v, c))
                          .join(' + ')
                      : '—'}
                    {r.payers > 0 && <span className="ml-1 text-xs text-slate-500">({r.payers})</span>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}
    </section>
  );
}
