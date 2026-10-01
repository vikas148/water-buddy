'use client';

import Link from 'next/link';
import { ColumnChart } from '@/components/column-chart';
import { Card, ErrorBox, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';
import { formatMoney, type Money } from '@/lib/money';

interface RevenueNow {
  now: { mrr: Money; arr: Money; paying: number; trials: number; revenueLast12Months: Money };
}

interface Dashboard {
  totalUsers: number;
  newUsers7d: number;
  openedApp24h: number;
  activeToday: number;
  active7d: number;
  active30d: number;
  suspended: number;
  averageMlToday: number;
  retention: { d1: number | null; d1Cohort: number; d7: number | null; d7Cohort: number };
  flags: { on: number; total: number };
  series: { day: string; activeUsers: number; newUsers: number; logs: number; ml: number }[];
}

function Stat({ label, value, note }: { label: string; value: string; note?: string }) {
  return (
    <Card className="p-4">
      <div className="text-sm text-slate-600">{label}</div>
      <div className="mt-1 text-2xl font-semibold text-slate-900">{value}</div>
      {note && <div className="mt-0.5 text-xs text-slate-500">{note}</div>}
    </Card>
  );
}

const n = (v: number) => v.toLocaleString();
const pct = (v: number | null) => (v === null ? '—' : `${v}%`);

export default function DashboardPage() {
  const { data, error } = useLoad(() => adminFetch<Dashboard>('/dashboard'));
  const { data: revenue } = useLoad(() => adminFetch<RevenueNow>('/revenue?months=2'));

  return (
    <div className="max-w-6xl">
      <PageHeader title="Dashboard">
        Live from the database, in UTC days. &quot;Active&quot; means the person logged water that day. Revenue in detail (MRR, ARR,
        churn, exports) is under <Link href="/revenue" className="text-blue-700 hover:underline">Revenue &amp; growth</Link>.
      </PageHeader>
      <ErrorBox error={error} />
      {!data && !error && <p className="text-slate-500">Loading…</p>}
      {data && (
        <>
          <div className="text-sm text-slate-600">Active today</div>
          <div className="text-5xl font-semibold text-slate-900">{n(data.activeToday)}</div>
          <div className="mt-6 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <Stat label="Users" value={n(data.totalUsers)} note={`${n(data.newUsers7d)} new in 7 days`} />
            <Stat label="Opened the app" value={n(data.openedApp24h)} note="last 24 hours" />
            <Stat label="Active in 7 / 30 days" value={`${n(data.active7d)} / ${n(data.active30d)}`} />
            <Stat label="Average water today" value={`${n(data.averageMlToday)} ml`} note="per active user" />
            <Stat label="Day 1 retention" value={pct(data.retention.d1)} note={`of ${n(data.retention.d1Cohort)} recent sign-ups`} />
            <Stat label="Day 7 retention" value={pct(data.retention.d7)} note={`of ${n(data.retention.d7Cohort)} sign-ups`} />
            <Stat label="Feature flags on" value={`${data.flags.on} of ${data.flags.total}`} note="see Feature launches" />
            <Stat label="Suspended accounts" value={n(data.suspended)} />
          </div>
          {revenue && (
            <div className="mt-3 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
              <Stat label="MRR" value={formatMoney(revenue.now.mrr).primary} note={formatMoney(revenue.now.mrr).secondary ?? 'monthly recurring revenue'} />
              <Stat label="ARR" value={formatMoney(revenue.now.arr).primary} note="MRR × 12" />
              <Stat label="Paying subscribers" value={n(revenue.now.paying)} note={`${n(revenue.now.trials)} in free trial`} />
              <Stat label="Revenue, last 12 months" value={formatMoney(revenue.now.revenueLast12Months).primary} note="after refunds" />
            </div>
          )}
          <div className="mt-6 grid gap-4 lg:grid-cols-2">
            <Card>
              <ColumnChart title="Active users per day" unit="users" points={data.series.map((d) => ({ label: d.day, value: d.activeUsers }))} />
            </Card>
            <Card>
              <ColumnChart title="New users per day" unit="users" points={data.series.map((d) => ({ label: d.day, value: d.newUsers }))} />
            </Card>
          </div>
          <p className="mt-6 text-sm text-slate-600">
            Something looks wrong after a launch? Turn the feature off in <Link href="/features" className="text-blue-700 hover:underline">Feature launches</Link>.
          </p>
        </>
      )}
    </div>
  );
}
