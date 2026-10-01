'use client';

import Link from 'next/link';
import { useState } from 'react';
import { Badge, Card, ErrorBox, formatDate, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';

interface Summary {
  plans: { plan: string; subscribers: number; in_trial: number; in_grace: number; canceling: number; mrrMicros: number; currency: string | null }[];
  new_30d: number;
  churned_30d: number;
  refunds_30d: number;
  on_hold: number;
  unacknowledged: number;
  promoPremium: number;
  packs30d: { productId: string; sold: number; refunded: number; revenueMicros: number; currency: string | null }[];
}

interface Subscription {
  user_id: string;
  product_id: string;
  base_plan: string | null;
  state: string;
  expires_at: string | null;
  auto_renew: boolean;
  in_trial: boolean;
  acknowledged: boolean;
  latest_order_id: string | null;
  price_micros: number | null;
  currency: string | null;
  updated_at: string;
}

const STATES = ['active', 'grace', 'canceled', 'on_hold', 'paused', 'pending', 'expired', 'revoked', 'replaced'];

const stateTone = (s: string) =>
  (s === 'active' ? 'green' : s === 'grace' || s === 'on_hold' || s === 'canceled' ? 'amber' : s === 'revoked' ? 'red' : 'slate') as
    | 'green'
    | 'amber'
    | 'red'
    | 'slate';

function money(micros: number | null, currency: string | null) {
  if (micros == null) return '—';
  try {
    return new Intl.NumberFormat(undefined, { style: 'currency', currency: currency ?? 'INR', maximumFractionDigits: 0 }).format(micros / 1e6);
  } catch {
    return `${(micros / 1e6).toFixed(0)} ${currency ?? ''}`;
  }
}

function Stat({ label, value, hint }: { label: string; value: React.ReactNode; hint?: string }) {
  return (
    <Card>
      <p className="text-xs text-slate-500">{label}</p>
      <p className="mt-1 text-2xl font-semibold tabular-nums text-slate-900">{value}</p>
      {hint && <p className="mt-1 text-xs text-slate-500">{hint}</p>}
    </Card>
  );
}

export default function PaymentsPage() {
  const { data: s, error } = useLoad(() => adminFetch<Summary>('/payments'));
  const [state, setState] = useState('');
  const { data: subs, error: subsError } = useLoad(() => adminFetch<Subscription[]>(`/payments/subscriptions${state ? `?state=${state}` : ''}`), [state]);

  const subscribers = s?.plans.reduce((n, p) => n + p.subscribers, 0) ?? 0;
  // Plans can be priced in different currencies; the total is only shown when they match.
  const currencies = new Set(s?.plans.map((p) => p.currency).filter(Boolean));
  const mrr = currencies.size <= 1 ? s?.plans.reduce((n, p) => n + p.mrrMicros, 0) : null;

  return (
    <div className="max-w-6xl">
      <PageHeader title="Payments">
        Premium subscriptions and Droplet packs as Google Play reports them. Play is the source of truth: refunds, cancellations and payment problems
        are handled in Play Console, and show up here within minutes (real-time notifications) or by the next nightly check.
      </PageHeader>
      <ErrorBox error={error ?? subsError} />
      {s && (
        <>
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <Stat label="Paying or in trial" value={subscribers.toLocaleString()} hint={`${s.promoPremium} more on promo Premium`} />
            <Stat
              label="Monthly revenue (estimate)"
              value={mrr != null ? money(mrr, [...currencies][0] ?? null) : 'Mixed currencies'}
              hint="Before Google's fee and tax. Yearly plans count as 1/12 a month; trials as 0."
            />
            <Stat label="New in the last 30 days" value={s.new_30d} hint={`${s.churned_30d} ended, ${s.refunds_30d} refunded`} />
            <Stat label="Payment on hold" value={s.on_hold} hint="Card declined; Premium is paused until Play collects." />
          </div>
          {s.unacknowledged > 0 && (
            <p className="mt-4 rounded-lg bg-amber-50 p-3 text-sm text-amber-800">
              {s.unacknowledged} active subscription{s.unacknowledged > 1 ? 's are' : ' is'} not acknowledged yet. Play refunds purchases that
              stay unacknowledged for 3 days; the nightly check retries them. If this stays above zero, check the API logs.
            </p>
          )}
          <h2 className="mt-8 mb-2 text-lg font-semibold text-slate-800">By plan</h2>
          <Card className="overflow-x-auto p-0">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-left text-xs text-slate-500">
                <tr>
                  <th className="px-4 py-2 font-medium">Plan</th>
                  <th className="px-4 py-2 text-right font-medium">Subscribers</th>
                  <th className="px-4 py-2 text-right font-medium">In free trial</th>
                  <th className="px-4 py-2 text-right font-medium">In grace period</th>
                  <th className="px-4 py-2 text-right font-medium">Canceled, still active</th>
                  <th className="px-4 py-2 text-right font-medium">Monthly revenue</th>
                </tr>
              </thead>
              <tbody>
                {s.plans.length === 0 && (
                  <tr>
                    <td colSpan={6} className="px-4 py-3 text-slate-500">
                      No subscribers yet.
                    </td>
                  </tr>
                )}
                {s.plans.map((p) => (
                  <tr key={p.plan} className="border-t border-slate-100">
                    <td className="px-4 py-2 font-mono">{p.plan}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{p.subscribers}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{p.in_trial}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{p.in_grace}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{p.canceling}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{money(p.mrrMicros, p.currency)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>

          <h2 className="mt-8 mb-2 text-lg font-semibold text-slate-800">Droplet packs, last 30 days</h2>
          <Card className="overflow-x-auto p-0">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-left text-xs text-slate-500">
                <tr>
                  <th className="px-4 py-2 font-medium">Pack</th>
                  <th className="px-4 py-2 text-right font-medium">Sold</th>
                  <th className="px-4 py-2 text-right font-medium">Refunded</th>
                  <th className="px-4 py-2 text-right font-medium">Revenue</th>
                </tr>
              </thead>
              <tbody>
                {s.packs30d.length === 0 && (
                  <tr>
                    <td colSpan={4} className="px-4 py-3 text-slate-500">
                      No packs sold in the last 30 days.
                    </td>
                  </tr>
                )}
                {s.packs30d.map((p) => (
                  <tr key={p.productId} className="border-t border-slate-100">
                    <td className="px-4 py-2 font-mono">{p.productId}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{p.sold}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{p.refunded}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{money(p.revenueMicros, p.currency)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>
        </>
      )}

      <div className="mt-8 mb-2 flex flex-wrap items-end justify-between gap-3">
        <h2 className="text-lg font-semibold text-slate-800">Subscriptions</h2>
        <label className="text-sm text-slate-600">
          State{' '}
          <select value={state} onChange={(e) => setState(e.target.value)} className={`${inputClass} inline-block w-40`}>
            <option value="">All</option>
            {STATES.map((st) => (
              <option key={st}>{st}</option>
            ))}
          </select>
        </label>
      </div>
      <Card className="overflow-x-auto p-0">
        <table className="w-full text-sm">
          <thead className="bg-slate-50 text-left text-xs text-slate-500">
            <tr>
              <th className="px-4 py-2 font-medium">User</th>
              <th className="px-4 py-2 font-medium">Plan</th>
              <th className="px-4 py-2 font-medium">State</th>
              <th className="px-4 py-2 font-medium">Ends / renews</th>
              <th className="px-4 py-2 text-right font-medium">Price</th>
              <th className="px-4 py-2 font-medium">Order</th>
              <th className="px-4 py-2 font-medium">Updated</th>
            </tr>
          </thead>
          <tbody>
            {subs?.length === 0 && (
              <tr>
                <td colSpan={7} className="px-4 py-3 text-slate-500">
                  Nothing here.
                </td>
              </tr>
            )}
            {subs?.map((sub, i) => (
              <tr key={`${sub.user_id}-${sub.latest_order_id ?? i}`} className="border-t border-slate-100">
                <td className="px-4 py-2">
                  <Link href={`/users/${sub.user_id}`} className="font-mono text-xs text-blue-700 hover:underline">
                    {sub.user_id.slice(0, 8)}…
                  </Link>
                </td>
                <td className="px-4 py-2 font-mono text-xs">{sub.base_plan ?? sub.product_id}</td>
                <td className="px-4 py-2">
                  <Badge tone={stateTone(sub.state)}>{sub.state}</Badge>
                  {sub.in_trial && <Badge tone="blue">trial</Badge>}
                  {!sub.acknowledged && ['active', 'grace', 'canceled'].includes(sub.state) && <Badge tone="red">not acknowledged</Badge>}
                </td>
                <td className="px-4 py-2 text-xs">
                  {formatDate(sub.expires_at)}
                  {sub.state === 'active' && !sub.auto_renew && <span className="text-amber-700"> (won&apos;t renew)</span>}
                </td>
                <td className="px-4 py-2 text-right tabular-nums">{money(sub.price_micros, sub.currency)}</td>
                <td className="px-4 py-2 font-mono text-xs text-slate-600">{sub.latest_order_id ?? '—'}</td>
                <td className="px-4 py-2 text-xs text-slate-500">{formatDate(sub.updated_at)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
      <p className="mt-2 text-xs text-slate-500">The latest 200. Search Play Console → Order management by order number to refund.</p>
    </div>
  );
}
