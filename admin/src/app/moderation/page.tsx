'use client';

import Link from 'next/link';
import { useState } from 'react';
import { Badge, Button, Card, ErrorBox, formatDate, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';

interface Report {
  id: string;
  reason: string;
  details: string | null;
  status: string;
  createdAt: string;
  reporter: string;
  reported: string;
  reportedName: string | null;
  reportedStatus: string | null;
  reportsAgainst: number;
  resolvedBy: string | null;
  resolvedAt: string | null;
  note: string | null;
}

const REASONS: Record<string, string> = { name: 'Their name', nudges: 'Too many nudges', other: 'Something else' };

export default function ModerationPage() {
  const [status, setStatus] = useState('open');
  const { data: reports, error, reload } = useLoad(() => adminFetch<Report[]>(`/reports?status=${status}`), [status]);

  return (
    <div className="max-w-5xl">
      <PageHeader title="Moderation & support">
        Reports from friends about names or nudges. Open the person to act: clear a rude name, suspend, or add a support note.
        Everything is saved in the audit log.
      </PageHeader>
      <div className="mb-4 flex gap-2">
        {['open', 'resolved', 'dismissed', 'all'].map((s) => (
          <Button key={s} variant={s === status ? 'primary' : 'secondary'} onClick={() => setStatus(s)}>
            {s[0].toUpperCase() + s.slice(1)}
          </Button>
        ))}
      </div>
      <ErrorBox error={error} />
      {reports?.length === 0 && <p className="text-slate-500">Nothing here. 🎉</p>}
      <div className="space-y-3">
        {reports?.map((r) => (
          <ReportCard key={r.id} report={r} onChange={reload} />
        ))}
      </div>
    </div>
  );
}

function ReportCard({ report: r, onChange }: { report: Report; onChange: () => Promise<void> }) {
  const [note, setNote] = useState('');
  const [error, setError] = useState<string | null>(null);

  async function close(status: 'resolved' | 'dismissed') {
    try {
      await adminFetch(`/reports/${r.id}`, { method: 'POST', body: JSON.stringify({ status, note }) });
      await onChange();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not save');
    }
  }

  return (
    <Card>
      <div className="flex flex-wrap items-start gap-3">
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <span className="font-medium text-slate-900">{REASONS[r.reason] ?? r.reason}</span>
            <Badge tone={r.status === 'open' ? 'amber' : 'slate'}>{r.status}</Badge>
            {r.reportsAgainst > 1 && <Badge tone="red">{r.reportsAgainst} reports about this person</Badge>}
          </div>
          <p className="mt-1 text-sm text-slate-700">
            About{' '}
            <Link href={`/users/${r.reported}`} className="text-blue-700 hover:underline">
              {r.reportedName ?? 'no name'}
            </Link>
            {r.reportedStatus && r.reportedStatus !== 'active' && ` (${r.reportedStatus})`} · by{' '}
            <Link href={`/users/${r.reporter}`} className="text-blue-700 hover:underline">
              the reporter
            </Link>{' '}
            · {formatDate(r.createdAt)}
          </p>
          {r.details && <p className="mt-2 rounded-lg bg-slate-50 p-2 text-sm text-slate-700">&ldquo;{r.details}&rdquo;</p>}
          {r.status !== 'open' && (
            <p className="mt-2 text-xs text-slate-500">
              {r.status} by {r.resolvedBy} · {formatDate(r.resolvedAt)}
              {r.note && ` · ${r.note}`}
            </p>
          )}
        </div>
      </div>
      {r.status === 'open' && (
        <div className="mt-3 flex flex-wrap items-center gap-2">
          <input value={note} onChange={(e) => setNote(e.target.value)} placeholder="Note (what you did)" className={`${inputClass} max-w-md`} />
          <Button variant="primary" onClick={() => close('resolved')}>
            Resolved
          </Button>
          <Button onClick={() => close('dismissed')}>Dismiss</Button>
        </div>
      )}
      <ErrorBox error={error} />
    </Card>
  );
}
