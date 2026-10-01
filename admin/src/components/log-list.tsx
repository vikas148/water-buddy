'use client';

import Link from 'next/link';
import { useState } from 'react';
import { Badge, Card } from '@/components/ui';

export interface LogEntry {
  id: string;
  at: string;
  level: 'error' | 'warn' | 'info';
  source: string;
  userId: string | null;
  method: string | null;
  route: string | null;
  path: string | null;
  status: number | null;
  ms: number | null;
  appVersion: number | null;
  message: string | null;
  detail: string | null;
}

const tone = { error: 'red', warn: 'amber', info: 'slate' } as const;
const label = { error: 'error', warn: 'warning', info: 'detail' } as const;

/** Server log rows; a row with a stack trace opens on click. */
export function LogList({ logs, showUser = true, empty = 'Nothing here.' }: { logs: LogEntry[]; showUser?: boolean; empty?: string }) {
  const [open, setOpen] = useState<string | null>(null);
  return (
    <Card className="p-0">
      <ul className="divide-y divide-slate-100 text-sm">
        {logs.length === 0 && <li className="px-5 py-3 text-slate-500">{empty}</li>}
        {logs.map((l) => (
          <li key={l.id} className="px-5 py-2">
            <button className="flex w-full flex-wrap items-baseline gap-x-3 gap-y-1 text-left" onClick={() => setOpen(open === l.id ? null : l.id)}>
              <span className="w-36 shrink-0 text-xs text-slate-500 tabular-nums">{new Date(l.at).toLocaleString()}</span>
              <Badge tone={tone[l.level]}>{label[l.level]}</Badge>
              {l.status != null && <span className="font-mono text-xs text-slate-700">{l.status}</span>}
              <span className="font-mono text-xs text-slate-800">{l.route ? `${l.method} ${l.path ?? l.route}` : l.source}</span>
              <span className="min-w-0 flex-1 truncate text-slate-600">{l.message}</span>
              <span className="text-xs text-slate-500 tabular-nums">
                {[l.ms != null && `${l.ms} ms`, l.appVersion && `app ${l.appVersion}`].filter(Boolean).join(' · ')}
              </span>
            </button>
            {open === l.id && (
              <div className="mt-2 space-y-1 rounded-lg bg-slate-50 p-3 text-xs text-slate-700">
                {l.route && <p>Route: <span className="font-mono">{l.method} {l.route}</span></p>}
                <p>Source: {l.source}</p>
                {l.message && <p className="whitespace-pre-wrap">Message: {l.message}</p>}
                {showUser && l.userId && (
                  <p>
                    User:{' '}
                    <Link href={`/users/${l.userId}`} className="font-mono text-blue-700 hover:underline">
                      {l.userId}
                    </Link>
                  </p>
                )}
                {l.detail && <pre className="mt-1 max-h-64 overflow-auto whitespace-pre-wrap font-mono text-[11px] text-slate-600">{l.detail}</pre>}
              </div>
            )}
          </li>
        ))}
      </ul>
    </Card>
  );
}
