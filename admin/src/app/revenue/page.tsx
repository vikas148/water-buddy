'use client';

import { useState } from 'react';
import { ColumnChart } from '@/components/column-chart';
import { Button, Card, ErrorBox, inputClass, PageHeader, useLoad, useReasonPrompt } from '@/components/ui';
import { adminDownload, adminFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';
import { formatMicros, formatMoney, moneyText, type Money } from '@/lib/money';

interface MonthRow {
  month: string;
  mrr: Money;
  arr: Money;
  paying: number;
  newSubs: number;
  churnedSubs: number;
  newMrr: Money;
  churnedMrr: Money;
  subscriptionRevenue: Money;
  packRevenue: Money;
  grossRevenue: Money;
  refunds: Money;
  netRevenue: Money;
  afterFee: Money;
  churnRate: number | null;
  mau: number;
  newUsers: number;
  payingShare: number | null;
}

interface Report {
  generatedAt: string;
  googleFee: number;
  rates: Record<string, number>;
  ratesUpdatedAt: Record<string, string>;
  currencies: string[];
  now: {
    mrr: Money;
    arr: Money;
    paying: number;
    trials: number;
    promoPremium: number;
    arppu: Money;
    churnRate: number | null;
    ltv: Money | null;
    revenueLast12Months: Money;
    users: number;
    mau: number;
    payingShare: number | null;
    everSubscribed: number;
    everPaid: number;
    trialConversion: { trials: number; converted: number; rate: number | null };
    unpricedOrders: number;
  };
  months: MonthRow[];
  cohorts: { cohort: string; size: number; retained: (number | null)[] }[];
}

function Tile({ label, money, value, note }: { label: string; money?: Money | null; value?: string; note?: string }) {
  const m = money !== undefined ? formatMoney(money) : null;
  return (
    <Card className="p-4">
      <div className="text-sm text-slate-600">{label}</div>
      <div className="mt-1 text-2xl font-semibold tabular-nums text-slate-900">{m ? m.primary : value}</div>
      {(m?.secondary || note) && <div className="mt-0.5 text-xs text-slate-500">{[m?.secondary, note].filter(Boolean).join(' · ')}</div>}
    </Card>
  );
}

const pct = (v: number | null) => (v == null ? '—' : `${v}%`);

/** Which currency the charts use: the only one, or US dollars when every month converts, or the biggest. */
function chartCurrency(r: Report): { code: string; pick: (m: Money) => number } {
  if (r.currencies.length <= 1) {
    const code = r.currencies[0] ?? 'INR';
    return { code, pick: (m) => (m.byCurrency[code] ?? 0) / 1e6 };
  }
  if (r.months.every((m) => m.mrr.usd != null && m.netRevenue.usd != null)) return { code: 'USD', pick: (m) => (m.usd ?? 0) / 1e6 };
  const code = [...r.currencies].sort((a, b) => (r.now.mrr.byCurrency[b] ?? 0) - (r.now.mrr.byCurrency[a] ?? 0))[0];
  return { code, pick: (m) => (m.byCurrency[code] ?? 0) / 1e6 };
}

export default function RevenuePage() {
  const { state } = useAuth();
  const role = state.status === 'signed-in' ? state.admin.role : null;
  const [months, setMonths] = useState(24);
  const { data: r, error, reload } = useLoad(() => adminFetch<Report>(`/revenue?months=${months}`), [months]);
  const [actionError, setActionError] = useState<string | null>(null);

  async function download(path: string, name: string) {
    try {
      await adminDownload(path, name);
      setActionError(null);
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Download failed');
    }
  }

  const today = new Date().toISOString().slice(0, 10);
  const chart = r ? chartCurrency(r) : null;
  const money0 = (v: number) => formatMicros(v * 1e6, chart?.code ?? 'INR');

  return (
    <div className="max-w-6xl">
      <PageHeader title="Revenue & growth">
        Worked out from the payments ledger: one row per Google Play order (each subscription charge, renewal and Droplet pack),
        at the price the app showed. Calendar months in UTC. Play Console&apos;s financial reports are what Google actually pays out.
      </PageHeader>
      <ErrorBox error={error ?? actionError} />
      <div className="mb-4 flex flex-wrap items-center gap-2">
        <Button onClick={() => download(`/revenue/monthly.csv?months=${months}`, `water-buddy-monthly-${today}.csv`)}>Download monthly CSV</Button>
        <Button onClick={() => download('/revenue/payments.csv', `water-buddy-payments-${today}.csv`)}>Download payments ledger</Button>
        <label className="ml-auto text-sm text-slate-600">
          Months{' '}
          <select value={months} onChange={(e) => setMonths(Number(e.target.value))} className={`${inputClass} inline-block w-24`}>
            {[12, 24, 36, 60].map((m) => (
              <option key={m}>{m}</option>
            ))}
          </select>
        </label>
      </div>
      {!r && !error && <p className="text-slate-500">Loading…</p>}
      {r && chart && (
        <>
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <Tile label="MRR (monthly recurring revenue)" money={r.now.mrr} />
            <Tile label="ARR (MRR × 12)" money={r.now.arr} />
            <Tile label="Paying subscribers" value={r.now.paying.toLocaleString()} note={`${r.now.trials} in free trial, ${r.now.promoPremium} on promo`} />
            <Tile label="Revenue, last 12 months" money={r.now.revenueLast12Months} note="after refunds, before Google's fee" />
            <Tile label="ARPPU (per paying subscriber a month)" money={r.now.arppu} />
            <Tile label="Monthly churn" value={pct(r.now.churnRate)} note="average of the last 3 full months" />
            <Tile label="Lifetime value (estimate)" money={r.now.ltv} value="—" note={r.now.ltv ? 'ARPPU ÷ monthly churn' : 'needs a few months of churn history'} />
            <Tile
              label="Paying share of active users"
              value={pct(r.now.payingShare)}
              note={`${r.now.mau.toLocaleString()} active this month · ${r.now.users.toLocaleString()} users in all`}
            />
          </div>
          <div className="mt-3 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <Tile
              label="Free trial → paid"
              value={pct(r.now.trialConversion.rate)}
              note={`${r.now.trialConversion.converted} of ${r.now.trialConversion.trials} trials started 15–120 days ago`}
            />
            <Tile label="Ever paid" value={r.now.everPaid.toLocaleString()} note={`${r.now.everSubscribed.toLocaleString()} ever subscribed`} />
          </div>
          {r.now.unpricedOrders > 0 && (
            <p className="mt-4 rounded-lg bg-amber-50 p-3 text-sm text-amber-800">
              {r.now.unpricedOrders} order{r.now.unpricedOrders > 1 ? 's have' : ' has'} no price (bought on an app version that didn&apos;t send it). They count
              as subscribers, but not in MRR or revenue.
            </p>
          )}

          <div className="mt-6 grid gap-4 lg:grid-cols-2">
            <Card>
              <ColumnChart
                title={`MRR by month (${chart.code})`}
                unit={chart.code}
                period="Month"
                axisLabel={(l) => l}
                format={money0}
                points={r.months.map((m) => ({ label: m.month, value: Math.round(chart.pick(m.mrr)) }))}
              />
            </Card>
            <Card>
              <ColumnChart
                title={`Revenue by month, after refunds (${chart.code})`}
                unit={chart.code}
                period="Month"
                axisLabel={(l) => l}
                format={money0}
                color="#16a34a"
                points={r.months.map((m) => ({ label: m.month, value: Math.round(chart.pick(m.netRevenue)) }))}
              />
            </Card>
            <Card>
              <ColumnChart title="Paying subscribers" unit="subscribers" period="Month" axisLabel={(l) => l} points={r.months.map((m) => ({ label: m.month, value: m.paying }))} />
            </Card>
            <Card>
              <ColumnChart title="Monthly active users" unit="users" period="Month" axisLabel={(l) => l} color="#64748b" points={r.months.map((m) => ({ label: m.month, value: m.mau }))} />
            </Card>
          </div>

          <h2 className="mt-8 mb-2 text-lg font-semibold text-slate-800">Month by month</h2>
          <Card className="overflow-x-auto p-0">
            <table className="w-full text-sm whitespace-nowrap tabular-nums">
              <thead className="bg-slate-50 text-left text-xs text-slate-500">
                <tr>
                  {['Month', 'MRR', 'ARR', 'Paying', 'New', 'Ended', 'Churn', 'Subscriptions', 'Droplet packs', 'Refunds', 'Net revenue', "After Google's fee", 'Active users', 'New users'].map((h, i) => (
                    <th key={h} className={`px-3 py-2 font-medium ${i ? 'text-right' : ''}`}>
                      {h}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {[...r.months].reverse().map((m) => (
                  <tr key={m.month} className="border-t border-slate-100">
                    <td className="px-3 py-2 font-medium">{m.month}</td>
                    <td className="px-3 py-2 text-right">{moneyText(m.mrr)}</td>
                    <td className="px-3 py-2 text-right">{moneyText(m.arr)}</td>
                    <td className="px-3 py-2 text-right">{m.paying}</td>
                    <td className="px-3 py-2 text-right text-green-700">{m.newSubs ? `+${m.newSubs}` : 0}</td>
                    <td className="px-3 py-2 text-right text-red-700">{m.churnedSubs ? `−${m.churnedSubs}` : 0}</td>
                    <td className="px-3 py-2 text-right">{pct(m.churnRate)}</td>
                    <td className="px-3 py-2 text-right">{moneyText(m.subscriptionRevenue)}</td>
                    <td className="px-3 py-2 text-right">{moneyText(m.packRevenue)}</td>
                    <td className="px-3 py-2 text-right">{moneyText(m.refunds)}</td>
                    <td className="px-3 py-2 text-right font-medium">{moneyText(m.netRevenue)}</td>
                    <td className="px-3 py-2 text-right">{moneyText(m.afterFee)}</td>
                    <td className="px-3 py-2 text-right">{m.mau.toLocaleString()}</td>
                    <td className="px-3 py-2 text-right">{m.newUsers.toLocaleString()}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>

          <h2 className="mt-8 mb-1 text-lg font-semibold text-slate-800">Retention by signup month</h2>
          <p className="mb-2 text-sm text-slate-600">Of the people who joined each month, the share who logged water in each month after (M0 is the month they joined).</p>
          <Cohorts cohorts={r.cohorts} />

          <Rates report={r} canEdit={role === 'owner' || role === 'admin'} onChanged={reload} onError={setActionError} />
          <Definitions fee={r.googleFee} />
        </>
      )}
    </div>
  );
}

function Cohorts({ cohorts }: { cohorts: Report['cohorts'] }) {
  const width = Math.max(1, ...cohorts.map((c) => c.retained.length));
  if (cohorts.length === 0) return <p className="text-sm text-slate-500">No sign-ups in the last 12 months.</p>;
  return (
    <Card className="overflow-x-auto p-0">
      <table className="w-full text-xs whitespace-nowrap tabular-nums">
        <thead className="bg-slate-50 text-left text-slate-500">
          <tr>
            <th className="px-3 py-2 font-medium">Joined</th>
            <th className="px-3 py-2 text-right font-medium">Users</th>
            {Array.from({ length: width }, (_, k) => (
              <th key={k} className="px-2 py-2 text-center font-medium">
                M{k}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {[...cohorts].reverse().map((c) => (
            <tr key={c.cohort} className="border-t border-slate-100">
              <td className="px-3 py-1.5 font-medium">{c.cohort}</td>
              <td className="px-3 py-1.5 text-right">{c.size.toLocaleString()}</td>
              {Array.from({ length: width }, (_, k) => {
                const v = c.retained[k];
                return (
                  <td key={k} className="px-1 py-1">
                    {v != null && (
                      <div
                        className="rounded px-1.5 py-1 text-center"
                        style={{ background: `rgba(37, 99, 235, ${0.08 + (v / 100) * 0.8})`, color: v > 45 ? 'white' : '#0f172a' }}
                      >
                        {v}%
                      </div>
                    )}
                  </td>
                );
              })}
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}

/** US dollar rates, entered by hand, so several currencies add up to one total. */
function Rates({ report, canEdit, onChanged, onError }: { report: Report; canEdit: boolean; onChanged: () => void; onError: (e: string | null) => void }) {
  const { ask, dialog } = useReasonPrompt();
  const [edit, setEdit] = useState<Record<string, string>>({});
  const [added, setAdded] = useState<string[]>([]);
  const codes = [...new Set([...report.currencies.filter((c) => c !== 'USD' && c !== '?'), ...Object.keys(report.rates), ...added])].sort();
  const [extra, setExtra] = useState('');

  async function save(currency: string, value: string) {
    const usdRate = value.trim() === '' ? null : Number(value);
    if (usdRate !== null && !(usdRate > 0)) return onError('The rate must be a number above 0');
    const reason = await ask(`Set the ${currency} rate?`, { detail: usdRate === null ? 'Removes the rate.' : `1 ${currency} = ${usdRate} USD` });
    if (!reason) return;
    try {
      await adminFetch('/revenue/rates', { method: 'PUT', body: JSON.stringify({ currency, usdRate, reason }) });
      onError(null);
      setEdit((e) => ({ ...e, [currency]: '' }));
      onChanged();
    } catch (e) {
      onError(e instanceof Error ? e.message : 'Could not save');
    }
  }

  return (
    <section className="mt-8">
      <h2 className="mb-1 text-lg font-semibold text-slate-800">Exchange rates</h2>
      <p className="mb-2 text-sm text-slate-600">
        Totals in US dollars use these rates. They&apos;re entered by hand, so check them before sharing numbers (for example with a buyer).
      </p>
      <Card>
        {codes.length === 0 && <p className="text-sm text-slate-500">All revenue so far is in one currency, so no rates are needed.</p>}
        <ul className="space-y-2 text-sm">
          {codes.map((c) => (
            <li key={c} className="flex flex-wrap items-center gap-2">
              <span className="w-12 font-mono">{c}</span>
              <span className="w-56 text-slate-700">
                {report.rates[c] ? `1 ${c} = ${report.rates[c]} USD` : <span className="text-amber-700">no rate yet</span>}
                {report.ratesUpdatedAt[c] && <span className="ml-1 text-xs text-slate-500">({new Date(report.ratesUpdatedAt[c]).toLocaleDateString()})</span>}
              </span>
              {canEdit && (
                <>
                  <input
                    value={edit[c] ?? ''}
                    onChange={(e) => setEdit((x) => ({ ...x, [c]: e.target.value.replace(/[^\d.]/g, '') }))}
                    placeholder="USD per unit"
                    className={`${inputClass} w-36`}
                  />
                  <Button disabled={!edit[c]} onClick={() => save(c, edit[c] ?? '')}>
                    Save
                  </Button>
                  {report.rates[c] && (
                    <Button variant="ghost" onClick={() => save(c, '')}>
                      Remove
                    </Button>
                  )}
                </>
              )}
            </li>
          ))}
        </ul>
        {canEdit && (
          <div className="mt-3 flex items-center gap-2 text-sm">
            <input value={extra} onChange={(e) => setExtra(e.target.value.toUpperCase().slice(0, 3))} placeholder="EUR" className={`${inputClass} w-20`} />
            <Button disabled={extra.length !== 3 || codes.includes(extra) || extra === 'USD'} onClick={() => {
                setAdded((a) => [...a, extra]);
                setExtra('');
              }}
            >
              Add a currency
            </Button>
          </div>
        )}
      </Card>
      {dialog}
    </section>
  );
}

function Definitions({ fee }: { fee: number }) {
  const items: [string, string][] = [
    ['MRR', 'For every subscription with a paid period running at that moment (month end; for this month, now), its latest charge as a monthly amount: yearly plans count 1/12. Free trials, promo Premium and refunded orders count as nothing.'],
    ['ARR', 'MRR × 12.'],
    ['Paying subscribers', 'Subscriptions with a paid period running at that moment.'],
    ['New and ended', 'New: the first paid charge of a subscription fell in that month. Ended: its paid time ran out that month with no renewal. Switching plan counts as one ended and one new.'],
    ['Churn', 'Subscriptions that ended in a month ÷ paying subscribers at the start of it. The headline is the average of the last three full months.'],
    ['ARPPU', 'MRR ÷ paying subscribers: what one paying subscriber brings in a month.'],
    ['Lifetime value', 'ARPPU ÷ monthly churn. A rough estimate; it settles once there are a few months of history.'],
    ['Revenue', 'Every order charged in the month (subscriptions and Droplet packs) at the price the app showed. Refunds count in the month they happened. Net = charged − refunds.'],
    ["After Google's fee", `Net × ${1 - fee}: Google keeps ${fee * 100}% of subscriptions (and of the first $1M a year of other sales). Before taxes.`],
    ['Active users', 'People who logged water at least once in the month.'],
    ['Retention', 'Of the people who joined in a month, the share who logged water in each later month.'],
  ];
  return (
    <section className="mt-8">
      <h2 className="mb-2 text-lg font-semibold text-slate-800">How these are calculated</h2>
      <Card>
        <dl className="grid gap-x-6 gap-y-3 text-sm md:grid-cols-[12rem_1fr]">
          {items.map(([term, text]) => (
            <div key={term} className="contents">
              <dt className="font-medium text-slate-800">{term}</dt>
              <dd className="text-slate-600">{text}</dd>
            </div>
          ))}
        </dl>
      </Card>
    </section>
  );
}
