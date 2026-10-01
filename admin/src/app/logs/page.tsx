'use client';

import { useEffect, useState } from 'react';
import { ColumnChart } from '@/components/column-chart';
import { LogList, type LogEntry } from '@/components/log-list';
import { Button, Card, ErrorBox, formatDate, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';

interface Summary {
  hours: number;
  requests: number;
  err4xx: number;
  err5xx: number;
  slow: number;
  avgMs: number | null;
  errorRate: number | null;
  hourly: { hour: string; requests: number; err4xx: number; err5xx: number }[];
  routes: { method: string; route: string; requests: number; err4xx: number; err5xx: number; avgMs: number | null; maxMs: number; slow: number }[];
  sources: { source: string; level: string; count: number; lastAt: string }[];
}

function Stat({ label, value, note, alert }: { label: string; value: string; note?: string; alert?: boolean }) {
  return (
    <Card className="p-4">
      <div className="text-sm text-slate-600">{label}</div>
      <div className={`mt-1 text-2xl font-semibold tabular-nums ${alert ? 'text-red-700' : 'text-slate-900'}`}>{value}</div>
      {note && <div className="mt-0.5 text-xs text-slate-500">{note}</div>}
    </Card>
  );
}

const LEVELS = [
  { key: 'error', label: 'Errors' },
  { key: 'warn', label: 'Warnings' },
  { key: 'info', label: 'Detailed logging' },
];

export default function LogsPage() {
  const [hours, setHours] = useState(24);
  const { data: s, error } = useLoad(() => adminFetch<Summary>(`/logs/summary?hours=${hours}`), [hours]);
  const [levels, setLevels] = useState<string[]>(['error', 'warn']);
  const [q, setQ] = useState('');
  const [query, setQuery] = useState('');
  const [source, setSource] = useState('');
  const [logs, setLogs] = useState<LogEntry[]>([]);
  const [more, setMore] = useState(false);
  const [logError, setLogError] = useState<string | null>(null);

  const params = (before?: string) =>
    new URLSearchParams({ level: levels.join(','), ...(query ? { q: query } : {}), ...(source ? { source } : {}), ...(before ? { before } : {}) }).toString();

  useEffect(() => {
    adminFetch<LogEntry[]>(`/logs?${params()}`)
      .then((rows) => {
        setLogs(rows);
        setMore(rows.length === 100);
        setLogError(null);
      })
      .catch((e) => setLogError(e instanceof Error ? e.message : 'Could not load'));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [levels, query, source]);

  async function loadOlder() {
    const last = logs[logs.length - 1];
    if (!last) return;
    try {
      const rows = await adminFetch<LogEntry[]>(`/logs?${params(last.id)}`);
      setLogs((l) => [...l, ...rows]);
      setMore(rows.length === 100);
    } catch (e) {
      setLogError(e instanceof Error ? e.message : 'Could not load');
    }
  }

  const toggle = (key: string) => setLevels((l) => (l.includes(key) ? l.filter((x) => x !== key) : [...l, key]));

  return (
    <div className="max-w-6xl">
      <PageHeader title="Server logs">
        Failed requests, warnings and errors from the server, and every request from users with detailed logging switched on (from their
        page). No request bodies or query strings are stored. Kept 30 days; traffic counts 90 days.
      </PageHeader>
      <ErrorBox error={error ?? logError} />
      <div className="mb-4 flex justify-end">
        <label className="text-sm text-slate-600">
          Period{' '}
          <select value={hours} onChange={(e) => setHours(Number(e.target.value))} className={`${inputClass} inline-block w-32`}>
            <option value={24}>24 hours</option>
            <option value={72}>3 days</option>
            <option value={168}>7 days</option>
            <option value={336}>14 days</option>
          </select>
        </label>
      </div>
      {s && (
        <>
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <Stat label="Requests" value={s.requests.toLocaleString()} note={`last ${s.hours} hours`} />
            <Stat label="Server errors (5xx)" value={s.err5xx.toLocaleString()} note={s.errorRate != null ? `${s.errorRate}% of requests` : undefined} alert={s.err5xx > 0} />
            <Stat label="Refused requests (4xx)" value={s.err4xx.toLocaleString()} note="bad input, not found, not allowed" />
            <Stat label="Average response" value={s.avgMs != null ? `${s.avgMs} ms` : '—'} note={`${s.slow} slower than 1 second`} />
          </div>
          <div className="mt-6 grid gap-4 lg:grid-cols-2">
            <Card>
              <ColumnChart
                title="Requests per hour"
                unit="requests"
                period="Hour"
                axisLabel={(l) => l.slice(11)}
                points={s.hourly.map((h) => ({ label: h.hour, value: h.requests }))}
              />
            </Card>
            <Card>
              <ColumnChart
                title="Failed requests per hour (4xx and 5xx)"
                unit="failed"
                period="Hour"
                axisLabel={(l) => l.slice(11)}
                color="#dc2626"
                points={s.hourly.map((h) => ({ label: h.hour, value: h.err4xx + h.err5xx }))}
              />
            </Card>
          </div>

          <h2 className="mt-8 mb-2 text-lg font-semibold text-slate-800">Routes</h2>
          <Card className="overflow-x-auto p-0">
            <table className="w-full text-sm whitespace-nowrap tabular-nums">
              <thead className="bg-slate-50 text-left text-xs text-slate-500">
                <tr>
                  <th className="px-4 py-2 font-medium">Route</th>
                  <th className="px-4 py-2 text-right font-medium">Requests</th>
                  <th className="px-4 py-2 text-right font-medium">4xx</th>
                  <th className="px-4 py-2 text-right font-medium">5xx</th>
                  <th className="px-4 py-2 text-right font-medium">Average</th>
                  <th className="px-4 py-2 text-right font-medium">Slowest</th>
                  <th className="px-4 py-2 text-right font-medium">Over 1 s</th>
                </tr>
              </thead>
              <tbody>
                {s.routes.length === 0 && (
                  <tr>
                    <td colSpan={7} className="px-4 py-3 text-slate-500">
                      No requests in this period.
                    </td>
                  </tr>
                )}
                {s.routes.map((r) => (
                  <tr key={`${r.method} ${r.route}`} className="border-t border-slate-100">
                    <td className="px-4 py-2 font-mono text-xs">
                      <button className="text-left text-blue-700 hover:underline" onClick={() => { setQ(r.route); setQuery(r.route); }}>
                        {r.method} {r.route}
                      </button>
                    </td>
                    <td className="px-4 py-2 text-right">{r.requests.toLocaleString()}</td>
                    <td className="px-4 py-2 text-right">{r.err4xx || ''}</td>
                    <td className={`px-4 py-2 text-right ${r.err5xx ? 'font-semibold text-red-700' : ''}`}>{r.err5xx || ''}</td>
                    <td className="px-4 py-2 text-right">{r.avgMs != null ? `${r.avgMs} ms` : '—'}</td>
                    <td className="px-4 py-2 text-right">{r.maxMs} ms</td>
                    <td className="px-4 py-2 text-right">{r.slow || ''}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>

          {s.sources.length > 0 && (
            <>
              <h2 className="mt-8 mb-2 text-lg font-semibold text-slate-800">Problems outside requests</h2>
              <Card className="p-0">
                <ul className="divide-y divide-slate-100 text-sm">
                  {s.sources.map((x) => (
                    <li key={`${x.source}-${x.level}`} className="flex flex-wrap items-center gap-3 px-5 py-2">
                      <button className="font-mono text-xs text-blue-700 hover:underline" onClick={() => setSource(x.source)}>
                        {x.source}
                      </button>
                      <span className={x.level === 'error' ? 'text-red-700' : 'text-amber-700'}>
                        {x.count} {x.level === 'error' ? 'errors' : 'warnings'}
                      </span>
                      <span className="text-xs text-slate-500">last {formatDate(x.lastAt)}</span>
                    </li>
                  ))}
                </ul>
              </Card>
            </>
          )}
        </>
      )}

      <div className="mt-8 mb-2 flex flex-wrap items-end gap-3">
        <h2 className="mr-auto text-lg font-semibold text-slate-800">Log</h2>
        <div className="flex gap-1">
          {LEVELS.map((l) => (
            <button
              key={l.key}
              onClick={() => toggle(l.key)}
              className={`rounded-full px-3 py-1 text-xs font-medium ${levels.includes(l.key) ? 'bg-blue-600 text-white' : 'bg-slate-100 text-slate-700'}`}
            >
              {l.label}
            </button>
          ))}
        </div>
        <form
          className="flex gap-2"
          onSubmit={(e) => {
            e.preventDefault();
            setQuery(q.trim());
          }}
        >
          <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Route, message or source" className={`${inputClass} w-64`} />
          <Button type="submit">Search</Button>
        </form>
        {(query || source) && (
          <Button variant="ghost" onClick={() => { setQ(''); setQuery(''); setSource(''); }}>
            Clear {source ? `source ${source}` : 'search'}
          </Button>
        )}
      </div>
      <LogList logs={logs} empty="No logs match. That's good news if you were looking for errors." />
      {more && (
        <div className="mt-3 text-center">
          <Button onClick={loadOlder}>Load older</Button>
        </div>
      )}
    </div>
  );
}
