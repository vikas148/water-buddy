'use client';

import { useState } from 'react';
import { ColumnChart } from '@/components/column-chart';
import { Badge, Button, Card, ErrorBox, formatDate, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminDownload, adminFetch } from '@/lib/api';

/** The public sign-up page (web/, Firebase Hosting). */
const PAGE_URL = 'https://waterbuddy.web.app';

interface Person {
  id: string;
  email: string;
  name: string | null;
  buddy: 'koi' | 'olli';
  platform: 'android' | 'iphone' | null;
  source: string | null;
  referredBy: string | null;
  claimedAt: string | null;
  createdAt: string;
}

interface Summary {
  total: number;
  last7d: number;
  last24h: number;
  referred: number;
  claimed: number;
  weekly: { week: string; signups: number }[];
  phones: { platform: string; signups: number }[];
  buddies: { buddy: string; signups: number }[];
  sources: { source: string; signups: number }[];
  sharers: { refCode: string; name: string | null; email: string; friends: number }[];
  people: Person[];
}

const LINKS = [
  { label: 'Instagram bio', src: 'ig' },
  { label: 'YouTube', src: 'yt' },
  { label: 'TikTok', src: 'tt' },
];

function Stat({ label, value, hint }: { label: string; value: number | string; hint?: string }) {
  return (
    <Card>
      <div className="text-xs text-slate-500">{label}</div>
      <div className="mt-1 text-2xl font-semibold tabular-nums">{value}</div>
      {hint && <div className="mt-1 text-xs text-slate-500">{hint}</div>}
    </Card>
  );
}

export default function WaitlistPage() {
  const [query, setQuery] = useState('');
  const [search, setSearch] = useState('');
  const { data, error, reload } = useLoad(() => adminFetch<Summary>(`/waitlist${search ? `?q=${encodeURIComponent(search)}` : ''}`), [search]);
  const [actionError, setActionError] = useState<string | null>(null);
  const [copied, setCopied] = useState<string | null>(null);

  async function copy(url: string) {
    await navigator.clipboard.writeText(url);
    setCopied(url);
    setTimeout(() => setCopied(null), 1500);
  }

  async function remove(p: Person) {
    if (!confirm(`Take ${p.email} off the waitlist? This can't be undone.`)) return;
    try {
      await adminFetch(`/waitlist/${p.id}`, { method: 'DELETE' });
      await reload();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Could not remove');
    }
  }

  const today = new Date().toISOString().slice(0, 10);

  return (
    <div className="max-w-5xl">
      <PageHeader title="Waitlist">
        People who reserved Koi or Olli on the sign-up page before the app is on Google Play. Add <code>?src=</code> to the link
        so you can see which place brings people in. Everyone also gets their own share link; friends who join through it count
        as referred. Joining earns 1 month of Premium free: it starts the first time they open the app signed in with the same
        email (once per person). iPhone people are emailed when the iPhone app is out; their month waits for them.
      </PageHeader>
      <ErrorBox error={error ?? actionError} />

      <Card className="mb-4">
        <div className="mb-2 text-sm font-medium text-slate-800">Links to share</div>
        <div className="grid gap-2">
          {[{ label: 'Plain link', src: '' }, ...LINKS].map((l) => {
            const url = l.src ? `${PAGE_URL}/?src=${l.src}` : PAGE_URL;
            return (
              <div key={l.label} className="flex flex-wrap items-center gap-2 text-sm">
                <span className="w-28 text-slate-500">{l.label}</span>
                <a className="font-mono text-blue-700 hover:underline" href={url} target="_blank" rel="noreferrer">
                  {url}
                </a>
                <Button onClick={() => copy(url)}>{copied === url ? 'Copied' : 'Copy'}</Button>
              </div>
            );
          })}
        </div>
      </Card>

      {data && (
        <>
          <div className="mb-4 grid grid-cols-2 gap-3 md:grid-cols-5">
            <Stat label="Signed up" value={data.total.toLocaleString()} />
            <Stat label="Last 7 days" value={data.last7d.toLocaleString()} />
            <Stat label="Last 24 hours" value={data.last24h.toLocaleString()} />
            <Stat label="Came from a friend's link" value={data.referred.toLocaleString()} hint={data.total ? `${Math.round((data.referred / data.total) * 100)}% of everyone` : undefined} />
            <Stat label="Free month started" value={data.claimed.toLocaleString()} hint="Opened the app with their waitlist email" />
          </div>

          <Card className="mb-4">
            <ColumnChart
              title="Sign-ups per week"
              unit="sign-ups"
              period="Week of"
              axisLabel={(w) => w.slice(5)}
              points={data.weekly.map((w) => ({ label: w.week, value: w.signups }))}
            />
          </Card>

          <div className="mb-4 grid gap-3 md:grid-cols-4">
            <Card>
              <div className="mb-2 text-sm font-medium text-slate-800">Phone</div>
              {data.phones.length === 0 && <div className="text-sm text-slate-500">No one yet.</div>}
              {data.phones.map((p) => (
                <div key={p.platform} className="flex justify-between text-sm">
                  <span>{p.platform === 'iphone' ? 'iPhone' : p.platform === 'android' ? 'Android' : p.platform}</span>
                  <span className="tabular-nums">
                    {p.signups.toLocaleString()}
                    {data.total ? <span className="text-slate-400"> · {Math.round((p.signups / data.total) * 100)}%</span> : null}
                  </span>
                </div>
              ))}
            </Card>
            <Card>
              <div className="mb-2 text-sm font-medium text-slate-800">Buddy reserved</div>
              {data.buddies.length === 0 && <div className="text-sm text-slate-500">No one yet.</div>}
              {data.buddies.map((b) => (
                <div key={b.buddy} className="flex justify-between text-sm">
                  <span className="capitalize">{b.buddy}</span>
                  <span className="tabular-nums">{b.signups.toLocaleString()}</span>
                </div>
              ))}
            </Card>
            <Card>
              <div className="mb-2 text-sm font-medium text-slate-800">Where they came from</div>
              {data.sources.length === 0 && <div className="text-sm text-slate-500">No one yet.</div>}
              {data.sources.map((s) => (
                <div key={s.source} className="flex justify-between text-sm">
                  <span>{s.source}</span>
                  <span className="tabular-nums">{s.signups.toLocaleString()}</span>
                </div>
              ))}
            </Card>
            <Card>
              <div className="mb-2 text-sm font-medium text-slate-800">Top sharers</div>
              {data.sharers.length === 0 && <div className="text-sm text-slate-500">No friends brought in yet.</div>}
              {data.sharers.map((s) => (
                <div key={s.refCode} className="flex justify-between gap-2 text-sm">
                  <span className="truncate">{s.name || s.email}</span>
                  <span className="tabular-nums">{s.friends} {s.friends === 1 ? 'friend' : 'friends'}</span>
                </div>
              ))}
            </Card>
          </div>
        </>
      )}

      <div className="mb-3 flex flex-wrap items-center gap-2">
        <form
          className="flex gap-2"
          onSubmit={(e) => {
            e.preventDefault();
            setSearch(query.trim());
          }}
        >
          <input className={inputClass} placeholder="Search email or name" value={query} onChange={(e) => setQuery(e.target.value)} />
          <Button type="submit">Search</Button>
        </form>
        <Button onClick={() => adminDownload('/waitlist/waitlist.csv', `water-buddy-waitlist-${today}.csv`).catch((e) => setActionError(e.message))}>
          Download CSV
        </Button>
      </div>

      <Card className="overflow-x-auto p-0">
        <table className="w-full text-sm">
          <thead className="bg-slate-50 text-left text-xs text-slate-500">
            <tr>
              <th className="px-4 py-2 font-medium">Joined</th>
              <th className="px-4 py-2 font-medium">Email</th>
              <th className="px-4 py-2 font-medium">Name</th>
              <th className="px-4 py-2 font-medium">Buddy</th>
              <th className="px-4 py-2 font-medium">Phone</th>
              <th className="px-4 py-2 font-medium">From</th>
              <th className="px-4 py-2 font-medium">Free month</th>
              <th className="px-4 py-2 font-medium" />
            </tr>
          </thead>
          <tbody>
            {data?.people.length === 0 && (
              <tr>
                <td className="px-4 py-6 text-center text-slate-500" colSpan={8}>
                  {search ? 'No one matches that search.' : 'No sign-ups yet. Share the link above!'}
                </td>
              </tr>
            )}
            {data?.people.map((p) => (
              <tr key={p.id} className="border-t border-slate-100">
                <td className="whitespace-nowrap px-4 py-2 text-slate-500">{formatDate(p.createdAt)}</td>
                <td className="px-4 py-2">{p.email}</td>
                <td className="px-4 py-2">{p.name || '—'}</td>
                <td className="px-4 py-2">
                  <Badge tone={p.buddy === 'koi' ? 'amber' : 'slate'}>{p.buddy === 'koi' ? 'Koi' : 'Olli'}</Badge>
                </td>
                <td className="px-4 py-2">{p.platform === 'iphone' ? 'iPhone' : p.platform === 'android' ? 'Android' : '—'}</td>
                <td className="px-4 py-2 text-slate-500">{p.referredBy ? 'a friend' : p.source || 'direct'}</td>
                <td className="px-4 py-2">{p.claimedAt ? <Badge tone="green">Started</Badge> : <span className="text-slate-400">Waiting</span>}</td>
                <td className="px-4 py-2 text-right">
                  <Button onClick={() => remove(p)}>Remove</Button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {data && data.people.length === 200 && <div className="px-4 py-2 text-xs text-slate-500">Showing the latest 200. Search, or download the CSV for everyone.</div>}
      </Card>
    </div>
  );
}
