'use client';

import Link from 'next/link';
import { useState } from 'react';
import { Badge, Button, Card, ErrorBox, formatDate, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';

interface UserRow {
  id: string;
  name: string | null;
  country: string | null;
  status: string;
  createdAt: string;
  lastSeenAt: string | null;
  appVersion: number | null;
  logs: number;
}

const statusTone = (s: string) => (s === 'active' ? 'green' : s === 'suspended' ? 'amber' : 'red') as 'green' | 'amber' | 'red';

export default function UsersPage() {
  const [q, setQ] = useState('');
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState('');
  const { data, error } = useLoad(
    () => adminFetch<UserRow[]>(`/users?${new URLSearchParams({ ...(query ? { q: query } : {}), ...(status ? { status } : {}) })}`),
    [query, status],
  );

  return (
    <div className="max-w-6xl">
      <PageHeader title="Users">
        People sign in anonymously, so search by user ID, Firebase UID or name. Names are masked; open a user and choose Reveal
        (with a reason) when you need them.
      </PageHeader>
      <form
        className="mb-4 flex flex-wrap gap-2"
        onSubmit={(e) => {
          e.preventDefault();
          setQuery(q.trim());
        }}
      >
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="User ID, Support ID, name or Play order (GPA.…)" className={`${inputClass} max-w-md`} />
        <select value={status} onChange={(e) => setStatus(e.target.value)} className="rounded-lg border border-slate-300 px-3 py-1.5 text-sm">
          <option value="">Any status</option>
          <option value="active">Active</option>
          <option value="suspended">Suspended</option>
        </select>
        <Button type="submit" variant="primary">
          Search
        </Button>
      </form>
      <ErrorBox error={error} />
      <Card className="overflow-x-auto p-0">
        <table className="w-full text-sm">
          <thead className="bg-slate-50 text-left text-xs text-slate-500">
            <tr>
              <th className="px-4 py-2 font-medium">User</th>
              <th className="px-4 py-2 font-medium">Status</th>
              <th className="px-4 py-2 font-medium">Country</th>
              <th className="px-4 py-2 font-medium">App</th>
              <th className="px-4 py-2 text-right font-medium">Drinks logged</th>
              <th className="px-4 py-2 font-medium">Joined</th>
              <th className="px-4 py-2 font-medium">Last opened</th>
            </tr>
          </thead>
          <tbody>
            {data?.map((u) => (
              <tr key={u.id} className="border-t border-slate-100 hover:bg-slate-50">
                <td className="px-4 py-2">
                  <Link href={`/users/${u.id}`} className="text-blue-700 hover:underline">
                    {u.name ?? 'No name'}
                  </Link>
                  <div className="font-mono text-xs text-slate-500">{u.id}</div>
                </td>
                <td className="px-4 py-2">
                  <Badge tone={statusTone(u.status)}>{u.status}</Badge>
                </td>
                <td className="px-4 py-2">{u.country ?? '—'}</td>
                <td className="px-4 py-2">{u.appVersion ?? '—'}</td>
                <td className="px-4 py-2 text-right tabular-nums">{u.logs.toLocaleString()}</td>
                <td className="px-4 py-2 text-slate-600">{formatDate(u.createdAt)}</td>
                <td className="px-4 py-2 text-slate-600">{formatDate(u.lastSeenAt)}</td>
              </tr>
            ))}
            {data?.length === 0 && (
              <tr>
                <td colSpan={7} className="px-4 py-6 text-center text-slate-500">
                  No users found.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </Card>
    </div>
  );
}
