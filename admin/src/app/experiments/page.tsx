'use client';

import { useState } from 'react';
import { Badge, Button, Card, ErrorBox, Field, formatDate, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';

interface Variant {
  key: string;
  weight: number;
  assigned: number;
  converted: number;
  /** Percent of assigned users who started Premium afterwards; null before anyone is assigned. */
  rate: number | null;
}

interface Experiment {
  key: string;
  description: string;
  variants: Variant[];
  active: boolean;
  startedAt: string | null;
  endedAt: string | null;
  updatedAt: string;
  updatedBy: string | null;
}

/** What the app does with each experiment it knows about (see BillingRepository in the Android app). */
const IN_APP: Record<string, string> = {
  paywall_plan: 'Which plan the paywall selects first. Variants the app understands: yearly, monthly.',
  trial_length: 'Which free-trial offer the paywall shows. Variants must match offer tags in Play Console, like trial-7d and trial-14d.',
};

export default function ExperimentsPage() {
  const { state } = useAuth();
  const canEdit = state.status === 'signed-in' && ['owner', 'admin'].includes(state.admin.role);
  const { data: experiments, error, reload } = useLoad(() => adminFetch<Experiment[]>('/experiments'));
  const [editing, setEditing] = useState<Experiment | 'new' | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);

  async function setActive(e: Experiment, active: boolean) {
    const question = active
      ? `Start "${e.key}"? Each user who opens the app gets one variant and keeps it.`
      : `Stop "${e.key}"? Everyone goes back to the app's default; results so far are kept.`;
    if (!window.confirm(question)) return;
    try {
      await adminFetch(`/experiments/${e.key}`, { method: 'PATCH', body: JSON.stringify({ active }) });
      setActionError(null);
      await reload();
    } catch (err) {
      setActionError(err instanceof Error ? err.message : 'Could not save');
    }
  }

  return (
    <div className="max-w-5xl">
      <PageHeader title="Experiments">
        Try two versions of the paywall on different people and see which one gets more of them to start Premium. Each user is put in
        one variant (in proportion to the weights) the first time the app fetches its settings while the experiment runs, and stays
        there. &quot;Started Premium&quot; counts subscriptions that began after the user was assigned. Give it a few hundred users
        per variant before trusting a difference.
      </PageHeader>
      <ErrorBox error={error ?? actionError} />
      {canEdit && (
        <div className="mb-4">
          <Button variant="primary" onClick={() => setEditing('new')}>
            New experiment
          </Button>
        </div>
      )}
      {editing && (
        <ExperimentEditor
          experiment={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)}
          onSaved={async () => {
            setEditing(null);
            await reload();
          }}
        />
      )}
      <div className="space-y-4">
        {experiments?.length === 0 && <p className="text-sm text-slate-500">No experiments yet.</p>}
        {experiments?.map((e) => {
          const best = Math.max(...e.variants.map((v) => v.rate ?? -1));
          return (
            <Card key={e.key}>
              <div className="flex flex-wrap items-start gap-4">
                <div className="min-w-0 flex-1">
                  <div className="flex items-center gap-2">
                    <span className="font-mono text-sm font-semibold text-slate-900">{e.key}</span>
                    {e.active ? <Badge tone="green">Running</Badge> : e.endedAt ? <Badge>Stopped</Badge> : <Badge>Not started</Badge>}
                  </div>
                  {e.description && <p className="mt-1 text-sm text-slate-600">{e.description}</p>}
                  <p className="mt-1 text-xs text-slate-500">
                    {IN_APP[e.key] ?? 'The app ignores this experiment until a release reads it.'}
                  </p>
                  <p className="mt-1 text-xs text-slate-500">
                    {e.startedAt ? `Started ${formatDate(e.startedAt)}` : 'Never started'}
                    {e.endedAt && ` · stopped ${formatDate(e.endedAt)}`}
                    {e.updatedBy && ` · last change by ${e.updatedBy}`}
                  </p>
                </div>
                {canEdit && (
                  <div className="flex gap-2">
                    <Button onClick={() => setEditing(e)}>Edit</Button>
                    {e.active ? (
                      <Button variant="danger" onClick={() => setActive(e, false)}>
                        Stop
                      </Button>
                    ) : (
                      <Button variant="primary" onClick={() => setActive(e, true)}>
                        Start
                      </Button>
                    )}
                  </div>
                )}
              </div>
              <table className="mt-4 w-full text-sm">
                <thead className="text-left text-xs text-slate-500">
                  <tr>
                    <th className="py-1 font-medium">Variant</th>
                    <th className="py-1 text-right font-medium">Weight</th>
                    <th className="py-1 text-right font-medium">Users</th>
                    <th className="py-1 text-right font-medium">Started Premium</th>
                    <th className="py-1 text-right font-medium">Rate</th>
                  </tr>
                </thead>
                <tbody>
                  {e.variants.map((v) => (
                    <tr key={v.key} className="border-t border-slate-100">
                      <td className="py-1.5 font-mono">{v.key}</td>
                      <td className="py-1.5 text-right tabular-nums">{v.weight}</td>
                      <td className="py-1.5 text-right tabular-nums">{v.assigned.toLocaleString()}</td>
                      <td className="py-1.5 text-right tabular-nums">{v.converted.toLocaleString()}</td>
                      <td className="py-1.5 text-right tabular-nums">
                        {v.rate == null ? '—' : `${v.rate}%`}
                        {v.rate != null && v.rate === best && e.variants.filter((x) => x.rate === best).length === 1 && v.assigned >= 100 && (
                          <Badge tone="green">ahead</Badge>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </Card>
          );
        })}
      </div>
    </div>
  );
}

function ExperimentEditor({ experiment, onClose, onSaved }: { experiment: Experiment | null; onClose: () => void; onSaved: () => Promise<void> }) {
  const [key, setKey] = useState(experiment?.key ?? '');
  const [description, setDescription] = useState(experiment?.description ?? '');
  const [variants, setVariants] = useState(
    experiment?.variants.map((v) => ({ key: v.key, weight: String(v.weight) })) ?? [
      { key: 'control', weight: '50' },
      { key: 'test', weight: '50' },
    ],
  );
  const [error, setError] = useState<string | null>(null);
  const assigned = experiment?.variants.some((v) => v.assigned > 0) ?? false;

  function change(i: number, field: 'key' | 'weight', value: string) {
    setVariants((list) => list.map((v, j) => (j === i ? { ...v, [field]: field === 'weight' ? value.replace(/\D/g, '') : value.trim().toLowerCase() } : v)));
  }

  async function save() {
    const body = {
      ...(experiment ? {} : { key: key.trim() }),
      description,
      variants: variants.map((v) => ({ key: v.key, weight: Number(v.weight) })),
    };
    try {
      await adminFetch(experiment ? `/experiments/${experiment.key}` : '/experiments', { method: experiment ? 'PATCH' : 'POST', body: JSON.stringify(body) });
      await onSaved();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not save');
    }
  }

  return (
    <Card className="mb-6 space-y-4 ring-2 ring-blue-200">
      <h2 className="text-lg font-semibold">{experiment ? `Edit ${experiment.key}` : 'New experiment'}</h2>
      <ErrorBox error={error} />
      <div className="grid gap-4 md:grid-cols-2">
        {!experiment && (
          <Field label="Key" hint="What the app reads, like paywall_copy. Needs an app release that uses it.">
            <input value={key} onChange={(e) => setKey(e.target.value.toLowerCase())} className={inputClass} />
          </Field>
        )}
        <Field label="Description">
          <input value={description} onChange={(e) => setDescription(e.target.value)} className={inputClass} />
        </Field>
      </div>
      <div>
        <p className="text-sm font-medium text-slate-800">Variants</p>
        {assigned && <p className="text-xs text-amber-700">People already in a variant stay there; new weights only affect new users.</p>}
        <div className="mt-2 space-y-2">
          {variants.map((v, i) => (
            <div key={i} className="flex gap-2">
              <input value={v.key} onChange={(e) => change(i, 'key', e.target.value)} placeholder="variant" className={`${inputClass} font-mono`} />
              <input value={v.weight} onChange={(e) => change(i, 'weight', e.target.value)} className={`${inputClass} w-20`} aria-label="Weight" />
              {variants.length > 2 && (
                <Button variant="ghost" onClick={() => setVariants((list) => list.filter((_, j) => j !== i))}>
                  Remove
                </Button>
              )}
            </div>
          ))}
        </div>
        {variants.length < 6 && (
          <Button variant="ghost" className="mt-2" onClick={() => setVariants((list) => [...list, { key: '', weight: '0' }])}>
            + Add variant
          </Button>
        )}
      </div>
      <div className="flex justify-end gap-2">
        <Button variant="ghost" onClick={onClose}>
          Cancel
        </Button>
        <Button variant="primary" onClick={save}>
          {experiment ? 'Save' : 'Create'}
        </Button>
      </div>
    </Card>
  );
}
