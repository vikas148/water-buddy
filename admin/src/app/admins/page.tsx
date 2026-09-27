'use client';

import { useState } from 'react';
import { Button, Card, ErrorBox, formatDate, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';
import type { AdminRole } from '@/lib/roles';

interface Admin {
  id: string;
  email: string;
  role: AdminRole;
  lastActionAt: string | null;
}

interface AuditEntry {
  id: string;
  action: string;
  target: string | null;
  reason: string | null;
  before: unknown;
  after: unknown;
  at: string;
  admin: string | null;
}

const ROLES: { role: AdminRole; what: string }[] = [
  { role: 'owner', what: 'Everything, including who has access' },
  { role: 'admin', what: 'Features, users, content, config' },
  { role: 'support', what: 'Users (masked details), notes, suspend' },
  { role: 'content', what: 'Artwork and message packs' },
  { role: 'analyst', what: 'Dashboard and flags, read-only' },
];

export default function AdminsPage() {
  const { state } = useAuth();
  const me = state.status === 'signed-in' ? state.admin.email : '';
  const { data: admins, error, setData } = useLoad(() => adminFetch<Admin[]>('/admins'));
  const [email, setEmail] = useState('');
  const [role, setRole] = useState<AdminRole>('support');
  const [actionError, setActionError] = useState<string | null>(null);

  async function run(fn: () => Promise<Admin[]>) {
    try {
      setData(await fn());
      setActionError(null);
      await audit.reload();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Something went wrong');
    }
  }

  const audit = useAudit();

  return (
    <div className="max-w-6xl">
      <PageHeader title="Admins & audit">
        Who can use this panel and what they did. People sign in with Google using the email you add here.
      </PageHeader>
      <ErrorBox error={error ?? actionError} />
      <div className="grid gap-4 lg:grid-cols-[2fr_1fr]">
        <Card className="p-0">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-left text-xs text-slate-500">
              <tr>
                <th className="px-4 py-2 font-medium">Email</th>
                <th className="px-4 py-2 font-medium">Role</th>
                <th className="px-4 py-2 font-medium">Last action</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {admins?.map((a) => (
                <tr key={a.id} className="border-t border-slate-100">
                  <td className="px-4 py-2">{a.email}</td>
                  <td className="px-4 py-2">
                    <select
                      value={a.role}
                      onChange={(e) => run(() => adminFetch(`/admins/${a.id}`, { method: 'PATCH', body: JSON.stringify({ role: e.target.value }) }))}
                      className="rounded-lg border border-slate-300 px-2 py-1 text-sm"
                    >
                      {ROLES.map((r) => (
                        <option key={r.role} value={r.role}>
                          {r.role}
                        </option>
                      ))}
                    </select>
                  </td>
                  <td className="px-4 py-2 text-slate-600">{formatDate(a.lastActionAt)}</td>
                  <td className="px-4 py-2 text-right">
                    {a.email !== me && (
                      <Button
                        variant="ghost"
                        onClick={() => confirm(`Remove ${a.email}? They can no longer sign in.`) && run(() => adminFetch(`/admins/${a.id}`, { method: 'DELETE' }))}
                      >
                        Remove
                      </Button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
        <Card>
          <h2 className="mb-3 font-medium">Add an admin</h2>
          <form
            className="space-y-2"
            onSubmit={(e) => {
              e.preventDefault();
              run(() => adminFetch('/admins', { method: 'POST', body: JSON.stringify({ email, role }) })).then(() => setEmail(''));
            }}
          >
            <input value={email} onChange={(e) => setEmail(e.target.value)} placeholder="name@gmail.com" className={inputClass} />
            <select value={role} onChange={(e) => setRole(e.target.value as AdminRole)} className={inputClass}>
              {ROLES.map((r) => (
                <option key={r.role} value={r.role}>
                  {r.role}: {r.what}
                </option>
              ))}
            </select>
            <Button type="submit" variant="primary" disabled={!email.includes('@')}>
              Add
            </Button>
          </form>
        </Card>
      </div>

      <section className="mt-8">
        <div className="mb-3 flex flex-wrap items-center gap-2">
          <h2 className="text-lg font-semibold text-slate-800">Audit log</h2>
          <select value={audit.action} onChange={(e) => audit.setAction(e.target.value)} className="ml-auto rounded-full border border-slate-300 px-3 py-1.5 text-sm">
            <option value="">All actions</option>
            <option value="flag.">Feature flags</option>
            <option value="config.">App config</option>
            <option value="message.">Message packs</option>
            <option value="art.">Artwork</option>
            <option value="user.">Users</option>
            <option value="admin.">Admins</option>
          </select>
        </div>
        <ErrorBox error={audit.error} />
        <Card className="overflow-x-auto p-0">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-left text-xs text-slate-500">
              <tr>
                <th className="px-4 py-2 font-medium">When</th>
                <th className="px-4 py-2 font-medium">Who</th>
                <th className="px-4 py-2 font-medium">Action</th>
                <th className="px-4 py-2 font-medium">Target</th>
                <th className="px-4 py-2 font-medium">Reason</th>
                <th className="px-4 py-2 font-medium">Change</th>
              </tr>
            </thead>
            <tbody>
              {audit.entries.map((e) => (
                <tr key={e.id} className="border-t border-slate-100 align-top">
                  <td className="px-4 py-2 whitespace-nowrap text-slate-600">{formatDate(e.at)}</td>
                  <td className="px-4 py-2">{e.admin ?? '—'}</td>
                  <td className="px-4 py-2 font-mono text-xs">{e.action}</td>
                  <td className="px-4 py-2 font-mono text-xs">{e.target ?? '—'}</td>
                  <td className="px-4 py-2 text-slate-700">{e.reason ?? '—'}</td>
                  <td className="max-w-sm px-4 py-2 font-mono text-xs break-all text-slate-600">
                    {e.before != null && <div>before: {JSON.stringify(e.before)}</div>}
                    {e.after != null && <div>after: {JSON.stringify(e.after)}</div>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
        {audit.more && (
          <Button className="mt-3" onClick={audit.loadMore}>
            Load older
          </Button>
        )}
      </section>
    </div>
  );
}

function useAudit() {
  const [action, setAction] = useState('');
  const [older, setOlder] = useState<AuditEntry[]>([]);
  const [more, setMore] = useState(true);
  const first = useLoad(async () => {
    const page = await adminFetch<AuditEntry[]>(`/audit${action ? `?action=${encodeURIComponent(action)}` : ''}`);
    setOlder([]);
    setMore(page.length === 100);
    return page;
  }, [action]);
  const entries = [...(first.data ?? []), ...older];

  async function loadMore() {
    const last = entries[entries.length - 1];
    if (!last) return;
    const page = await adminFetch<AuditEntry[]>(`/audit?${new URLSearchParams({ before: last.id, ...(action ? { action } : {}) })}`);
    setOlder((o) => [...o, ...page]);
    setMore(page.length === 100);
  }

  return { action, setAction, entries, more, loadMore, error: first.error, reload: first.reload };
}
