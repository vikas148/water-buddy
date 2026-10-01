'use client';

import { useEffect, useState } from 'react';
import { countryLabel, LINKS, MAX, PushPreview } from '@/components/notify';
import { Badge, Button, Card, ErrorBox, Field, formatDate, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';

interface Audience {
  countries?: string[];
  minAppVersion?: number;
  premium?: 'premium' | 'free';
  activeWithinDays?: number;
  inactiveForDays?: number;
  joinedWithinDays?: number;
  userIds?: string[];
}

interface Campaign {
  id: string;
  kind: 'campaign' | 'direct';
  title: string;
  body: string;
  link: string | null;
  audience: Audience;
  status: 'draft' | 'scheduled' | 'sending' | 'sent' | 'canceled';
  scheduledAt: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  lastError: string | null;
  sent: number;
  skipped: number;
  failed: number;
  opened: number;
  createdAt: string;
  createdBy: string | null;
}

interface Estimate {
  matched: number;
  reachable: number;
  will_get: number;
  weeklyLimit: number;
}

const STATUS_TONE = { draft: 'slate', scheduled: 'blue', sending: 'amber', sent: 'green', canceled: 'red' } as const;

/** "In: IN, Free only, active in the last 7 days". */
function describeAudience(a: Audience) {
  const parts: string[] = [];
  if (a.userIds?.length) parts.push(`${a.userIds.length} chosen user${a.userIds.length > 1 ? 's' : ''}`);
  if (a.countries?.length) parts.push(`in ${a.countries.map(countryLabel).join(', ')}`);
  if (a.premium) parts.push(a.premium === 'premium' ? 'Premium only' : 'free users only');
  if (a.activeWithinDays) parts.push(`drank water in the last ${a.activeWithinDays} days`);
  if (a.inactiveForDays) parts.push(`away ${a.inactiveForDays}+ days`);
  if (a.joinedWithinDays) parts.push(`joined in the last ${a.joinedWithinDays} days`);
  if (a.minAppVersion) parts.push(`app version ${a.minAppVersion}+`);
  return parts.length ? parts.join(' · ') : 'Everyone';
}

/** Countries your active users are in, as toggles; none picked means every country. */
function CountryPicker({ value, onChange }: { value: string[]; onChange: (codes: string[]) => void }) {
  const { data } = useLoad(() => adminFetch<{ code: string; users: number }[]>('/campaigns/countries'));
  const [other, setOther] = useState('');
  const known = new Set(data?.map((c) => c.code));
  const toggle = (code: string) => onChange(value.includes(code) ? value.filter((c) => c !== code) : [...value, code]);
  return (
    <Field label="Countries" hint={value.length ? 'Only people in the countries picked.' : 'None picked: every country.'}>
      <div className="flex flex-wrap items-center gap-1.5">
        {data?.map((c) => (
          <button
            key={c.code}
            type="button"
            onClick={() => toggle(c.code)}
            className={`rounded-full px-3 py-1 text-xs font-medium ${value.includes(c.code) ? 'bg-blue-600 text-white' : 'bg-slate-100 text-slate-700 hover:bg-slate-200'}`}
          >
            {countryLabel(c.code)} · {c.users.toLocaleString()}
          </button>
        ))}
        {value
          .filter((c) => !known.has(c))
          .map((c) => (
            <button key={c} type="button" onClick={() => toggle(c)} className="rounded-full bg-blue-600 px-3 py-1 text-xs font-medium text-white">
              {countryLabel(c)} ✕
            </button>
          ))}
        <input
          value={other}
          onChange={(e) => setOther(e.target.value.replace(/[^a-z]/gi, '').toUpperCase().slice(0, 2))}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && other.length === 2) {
              e.preventDefault();
              if (!value.includes(other)) onChange([...value, other]);
              setOther('');
            }
          }}
          placeholder="Other: code + Enter"
          className={`${inputClass} w-40`}
          aria-label="Add a country by its two-letter code"
        />
      </div>
    </Field>
  );
}

const num = (v: string) => (v.trim() === '' ? undefined : Number(v));

function Editor({ start, onSaved, onCancel }: { start: Campaign | null; onSaved: (c: Campaign) => void; onCancel: () => void }) {
  const a = start?.audience ?? {};
  const [title, setTitle] = useState(start?.title ?? '');
  const [body, setBody] = useState(start?.body ?? '');
  const [link, setLink] = useState(start?.link ?? 'home');
  const [countries, setCountries] = useState<string[]>(a.countries ?? []);
  const [premium, setPremium] = useState<string>(a.premium ?? '');
  const [active, setActive] = useState(a.activeWithinDays?.toString() ?? '');
  const [away, setAway] = useState(a.inactiveForDays?.toString() ?? '');
  const [joined, setJoined] = useState(a.joinedWithinDays?.toString() ?? '');
  const [version, setVersion] = useState(a.minAppVersion?.toString() ?? '');
  const [users, setUsers] = useState(a.userIds?.join('\n') ?? '');
  const [estimate, setEstimate] = useState<Estimate | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const audience: Audience = {
    countries,
    premium: (premium || undefined) as Audience['premium'],
    activeWithinDays: num(active),
    inactiveForDays: num(away),
    joinedWithinDays: num(joined),
    minAppVersion: num(version),
    userIds: users.split(/[\s,]+/).filter(Boolean),
  };
  const key = JSON.stringify(audience);

  // Who it reaches, updated as the audience changes.
  useEffect(() => {
    const t = setTimeout(() => {
      adminFetch<Estimate>('/campaigns/estimate', { method: 'POST', body: JSON.stringify({ audience: JSON.parse(key) }) })
        .then((e) => {
          setEstimate(e);
          setError(null);
        })
        .catch((e) => {
          setEstimate(null);
          setError(e instanceof Error ? e.message : 'Could not count');
        });
    }, 400);
    return () => clearTimeout(t);
  }, [key]);

  async function save() {
    setSaving(true);
    try {
      const payload = JSON.stringify({ title, body, link, audience });
      const c = start
        ? await adminFetch<Campaign>(`/campaigns/${start.id}`, { method: 'PATCH', body: payload })
        : await adminFetch<Campaign>('/campaigns', { method: 'POST', body: payload });
      onSaved(c);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not save');
    } finally {
      setSaving(false);
    }
  }

  return (
    <Card className="mb-6">
      <h2 className="mb-4 text-lg font-semibold text-slate-900">{start ? 'Edit campaign' : 'New campaign'}</h2>
      <div className="grid gap-6 lg:grid-cols-[1fr_18rem]">
        <div className="space-y-4">
          <Field label={`Title (${title.length}/${MAX.title})`}>
            <input value={title} maxLength={MAX.title} onChange={(e) => setTitle(e.target.value)} className={inputClass} placeholder="New buddy in the Shop! 🐸" />
          </Field>
          <Field label={`Message (${body.length}/${MAX.body})`} hint="Kind and short. The buddy never suffers and we never shame anyone.">
            <textarea value={body} maxLength={MAX.body} onChange={(e) => setBody(e.target.value)} rows={3} className={inputClass} placeholder="Froggy just hopped in. Come say hi!" />
          </Field>
          <Field label="Tapping it opens">
            <select value={link} onChange={(e) => setLink(e.target.value)} className={inputClass}>
              {LINKS.map(([k, label]) => (
                <option key={k} value={k}>
                  {label}
                </option>
              ))}
            </select>
          </Field>

          <h3 className="pt-2 text-sm font-semibold text-slate-800">Who gets it (all that you fill in must match; nothing = everyone)</h3>
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="sm:col-span-2">
              <CountryPicker value={countries} onChange={setCountries} />
            </div>
            <Field label="Premium">
              <select value={premium} onChange={(e) => setPremium(e.target.value)} className={inputClass}>
                <option value="">Anyone</option>
                <option value="free">Free users only</option>
                <option value="premium">Premium only</option>
              </select>
            </Field>
            <Field label="Drank water in the last … days" hint="Active users">
              <input value={active} onChange={(e) => setActive(e.target.value.replace(/\D/g, ''))} className={inputClass} placeholder="e.g. 7" />
            </Field>
            <Field label="Hasn't opened the app for … days or more" hint="Win back people who drifted away">
              <input value={away} onChange={(e) => setAway(e.target.value.replace(/\D/g, ''))} className={inputClass} placeholder="e.g. 14" />
            </Field>
            <Field label="Joined in the last … days">
              <input value={joined} onChange={(e) => setJoined(e.target.value.replace(/\D/g, ''))} className={inputClass} placeholder="e.g. 30" />
            </Field>
            <Field label="App version at least" hint="For features only newer apps have">
              <input value={version} onChange={(e) => setVersion(e.target.value.replace(/\D/g, ''))} className={inputClass} />
            </Field>
          </div>
          <Field label="Only these users" hint="User IDs from user pages, one per line (optional)">
            <textarea value={users} onChange={(e) => setUsers(e.target.value)} rows={2} className={`${inputClass} font-mono text-xs`} />
          </Field>
        </div>
        <div className="space-y-4">
          <PushPreview title={title} body={body} />
          <div className="rounded-xl bg-blue-50 p-4 text-sm text-blue-900">
            {estimate ? (
              <>
                <p className="text-2xl font-semibold tabular-nums">{estimate.will_get.toLocaleString()}</p>
                <p>would get it now</p>
                <p className="mt-2 text-xs text-blue-800">
                  {estimate.matched.toLocaleString()} match, {estimate.reachable.toLocaleString()} have the app with pushes set up.
                  {estimate.reachable > estimate.will_get && ` ${estimate.reachable - estimate.will_get} already had ${estimate.weeklyLimit} campaigns this week.`}
                </p>
              </>
            ) : (
              <p>Counting…</p>
            )}
          </div>
        </div>
      </div>
      <ErrorBox error={error} />
      <div className="mt-4 flex justify-end gap-2">
        <Button variant="ghost" onClick={onCancel}>
          Cancel
        </Button>
        <Button variant="primary" disabled={saving || !title.trim() || !body.trim()} onClick={save}>
          {start ? 'Save changes' : 'Save as draft'}
        </Button>
      </div>
    </Card>
  );
}

/** Local "2026-10-02T09:30" for a datetime input, an hour from now. */
function inAnHour() {
  const d = new Date(Date.now() + 3_600_000);
  d.setMinutes(0, 0, 0);
  return new Date(d.getTime() - d.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}

function CampaignCard({ c, onChange, onEdit }: { c: Campaign; onChange: () => void; onEdit: () => void }) {
  const [tester, setTester] = useState('');
  const [when, setWhen] = useState(inAnHour());
  const [panel, setPanel] = useState<'test' | 'schedule' | 'send' | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function run(path: string, init: RequestInit = { method: 'POST' }, done?: string) {
    setBusy(true);
    try {
      await adminFetch(path, init);
      setError(null);
      setMessage(done ?? null);
      setPanel(null);
      onChange();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Something went wrong');
    } finally {
      setBusy(false);
    }
  }

  const editable = c.status === 'draft' || c.status === 'scheduled';
  const openRate = c.sent ? Math.round((c.opened / c.sent) * 1000) / 10 : null;

  return (
    <Card>
      <div className="flex flex-wrap items-start gap-3">
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <h3 className="font-semibold text-slate-900">{c.title}</h3>
            <Badge tone={STATUS_TONE[c.status]}>{c.status === 'canceled' ? 'cancelled' : c.status}</Badge>
            {c.kind === 'direct' && <Badge tone="blue">direct message</Badge>}
          </div>
          <p className="mt-0.5 text-sm text-slate-700">{c.body}</p>
          <p className="mt-1 text-xs text-slate-500">
            {describeAudience(c.audience)} · opens {LINKS.find(([k]) => k === (c.link ?? 'home'))?.[1] ?? c.link}
          </p>
          <p className="mt-0.5 text-xs text-slate-500">
            {c.status === 'scheduled' && `Sends ${formatDate(c.scheduledAt)} · `}
            {c.startedAt && `Started ${formatDate(c.startedAt)} · `}
            {c.finishedAt && `${c.status === 'canceled' ? 'Cancelled' : 'Finished'} ${formatDate(c.finishedAt)} · `}
            by {c.createdBy ?? 'unknown'}
          </p>
        </div>
        {(c.status === 'sending' || c.status === 'sent' || (c.status === 'canceled' && c.sent > 0)) && (
          <div className="grid grid-cols-4 gap-3 text-center text-xs text-slate-500">
            <div>
              <div className="text-lg font-semibold text-slate-900 tabular-nums">{c.sent.toLocaleString()}</div>sent
            </div>
            <div>
              <div className="text-lg font-semibold text-slate-900 tabular-nums">{c.opened.toLocaleString()}</div>opened{openRate !== null && ` (${openRate}%)`}
            </div>
            <div
              title={
                c.kind === 'direct'
                  ? 'No phone that gets pushes: notifications off, the app not installed, or it never registered'
                  : 'At the weekly limit, or no phone that gets pushes'
              }
            >
              <div className="text-lg font-semibold text-slate-900 tabular-nums">{c.skipped.toLocaleString()}</div>
              {c.kind === 'direct' ? 'no phone' : 'skipped'}
            </div>
            <div title="The app was uninstalled">
              <div className="text-lg font-semibold text-slate-900 tabular-nums">{c.failed.toLocaleString()}</div>not delivered
            </div>
          </div>
        )}
      </div>

      {c.lastError && c.status === 'sending' && (
        <p className="mt-3 rounded-lg bg-red-50 p-3 text-sm text-red-700">
          Not sent yet: {c.lastError}. It tries again every few minutes; &quot;Keep sending&quot; tries now.
        </p>
      )}
      {c.status === 'sent' && c.sent === 0 && c.skipped > 0 && (
        <p className="mt-3 rounded-lg bg-amber-50 p-3 text-sm text-amber-800">
          Nobody got it: {c.kind === 'direct' ? "none of them has a phone that gets pushes (notifications off, or the app hasn't registered yet)" : 'everyone matched was at the weekly limit or has no phone that gets pushes'}.
          The 🔔 column on the Users page shows who can get pushes.
        </p>
      )}
      <div className="mt-3 flex flex-wrap gap-2">
        {editable && <Button onClick={onEdit}>Edit</Button>}
        {c.status !== 'canceled' && <Button onClick={() => setPanel(panel === 'test' ? null : 'test')}>Send a test</Button>}
        {editable && <Button onClick={() => setPanel(panel === 'schedule' ? null : 'schedule')}>{c.status === 'scheduled' ? 'Change time' : 'Schedule'}</Button>}
        {editable && (
          <Button variant="primary" onClick={() => setPanel(panel === 'send' ? null : 'send')}>
            Send now
          </Button>
        )}
        {c.status === 'sending' && (
          <Button disabled={busy} onClick={() => run(`/campaigns/${c.id}/continue`)}>
            Keep sending
          </Button>
        )}
        {(c.status === 'scheduled' || c.status === 'sending') && (
          <Button variant="ghost" disabled={busy} onClick={() => run(`/campaigns/${c.id}/cancel`, { method: 'POST' }, 'Cancelled.')}>
            Cancel campaign
          </Button>
        )}
        {(c.status === 'draft' || c.status === 'canceled') && (
          <Button variant="ghost" disabled={busy} onClick={() => run(`/campaigns/${c.id}`, { method: 'DELETE' })}>
            Delete
          </Button>
        )}
      </div>

      {panel === 'test' && (
        <form
          className="mt-3 flex flex-wrap items-center gap-2 rounded-lg bg-slate-50 p-3 text-sm"
          onSubmit={(e) => {
            e.preventDefault();
            run(`/campaigns/${c.id}/test`, { method: 'POST', body: JSON.stringify({ user: tester }) }, 'Test sent. Check the phone.');
          }}
        >
          <input value={tester} onChange={(e) => setTester(e.target.value)} placeholder="Support ID (app → More) or user ID" className={`${inputClass} w-80`} />
          <Button type="submit" disabled={busy || tester.trim().length < 3}>
            Send test
          </Button>
          <span className="text-xs text-slate-500">Goes to that one phone only and isn&apos;t counted.</span>
        </form>
      )}
      {panel === 'schedule' && (
        <form
          className="mt-3 flex flex-wrap items-center gap-2 rounded-lg bg-slate-50 p-3 text-sm"
          onSubmit={(e) => {
            e.preventDefault();
            run(`/campaigns/${c.id}/schedule`, { method: 'POST', body: JSON.stringify({ at: new Date(when).toISOString() }) }, 'Scheduled.');
          }}
        >
          <input type="datetime-local" value={when} onChange={(e) => setWhen(e.target.value)} className={`${inputClass} w-56`} />
          <span className="text-xs text-slate-500">Your time zone. Mornings and early evenings work best.</span>
          <Button type="submit" disabled={busy || !when}>
            Schedule
          </Button>
        </form>
      )}
      {panel === 'send' && <SendNow c={c} busy={busy} onSend={() => run(`/campaigns/${c.id}/send`, { method: 'POST' }, 'Sending started.')} onCancel={() => setPanel(null)} />}
      {message && !error && <p className="mt-2 text-sm text-green-700">{message}</p>}
      <ErrorBox error={error} />
    </Card>
  );
}

/** "Send to 1,234 people now?" with the live count. */
function SendNow({ c, busy, onSend, onCancel }: { c: Campaign; busy: boolean; onSend: () => void; onCancel: () => void }) {
  const [n, setN] = useState<number | null>(null);
  useEffect(() => {
    adminFetch<Estimate>('/campaigns/estimate', { method: 'POST', body: JSON.stringify({ audience: c.audience }) })
      .then((e) => setN(e.will_get))
      .catch(() => setN(null));
  }, [c.audience]);
  return (
    <div className="mt-3 flex flex-wrap items-center gap-2 rounded-lg bg-amber-50 p-3 text-sm text-amber-900">
      <span>Send to {n === null ? '…' : n.toLocaleString()} people now? This can&apos;t be undone.</span>
      <Button variant="primary" disabled={busy || n === 0} onClick={onSend}>
        Yes, send
      </Button>
      <Button variant="ghost" onClick={onCancel}>
        No
      </Button>
    </div>
  );
}

export default function CampaignsPage() {
  const [kind, setKind] = useState<'campaign' | 'direct'>('campaign');
  const { data, error, reload } = useLoad(() => adminFetch<Campaign[]>(`/campaigns?kind=${kind}`), [kind]);
  const [editing, setEditing] = useState<Campaign | 'new' | null>(null);
  const sending = data?.some((c) => c.status === 'sending');

  // While a campaign is sending, keep the numbers fresh.
  useEffect(() => {
    if (!sending) return;
    const t = setInterval(reload, 5_000);
    return () => clearInterval(t);
  }, [sending, reload]);

  return (
    <div className="max-w-5xl">
      <PageHeader title="Campaigns">
        Push messages to groups of users: news, new buddies, tips, or a hello to people who drifted away. Everyone gets each campaign
        once and at most 2 campaigns a week. Phones show them under &quot;News and tips&quot; (people can turn that off) and quietly during
        their sleep hours.
      </PageHeader>
      <div className="mb-4 flex gap-2">
        <Button variant={kind === 'campaign' ? 'primary' : 'secondary'} onClick={() => setKind('campaign')}>
          Campaigns
        </Button>
        <Button variant={kind === 'direct' ? 'primary' : 'secondary'} onClick={() => setKind('direct')}>
          Direct messages
        </Button>
      </div>
      {kind === 'direct' && (
        <p className="mb-4 text-sm text-slate-600">
          Messages sent from the Users page or a user&apos;s page to people you picked. They go out at once and don&apos;t count towards the weekly limit.
        </p>
      )}
      <ErrorBox error={error} />
      {kind === 'direct' ? null : editing ? (
        <Editor
          key={editing === 'new' ? 'new' : editing.id}
          start={editing === 'new' ? null : editing}
          onCancel={() => setEditing(null)}
          onSaved={() => {
            setEditing(null);
            reload();
          }}
        />
      ) : (
        <div className="mb-6">
          <Button variant="primary" onClick={() => setEditing('new')}>
            New campaign
          </Button>
        </div>
      )}
      {!data && !error && <p className="text-slate-500">Loading…</p>}
      {data?.length === 0 && kind === 'direct' && (
        <Card>
          <p className="text-sm text-slate-600">No direct messages yet. Send one from the Users page (tick people) or from a user&apos;s page.</p>
        </Card>
      )}
      {data?.length === 0 && kind === 'campaign' && !editing && (
        <Card>
          <p className="text-sm text-slate-600">
            No campaigns yet. Ideas: announce a new buddy, invite people to try Premium, or a gentle &quot;we miss you&quot; to people away for 14+ days.
          </p>
        </Card>
      )}
      <div className="space-y-4">
        {data?.map((c) => (
          <CampaignCard key={c.id} c={c} onChange={reload} onEdit={() => setEditing(c)} />
        ))}
      </div>
    </div>
  );
}
