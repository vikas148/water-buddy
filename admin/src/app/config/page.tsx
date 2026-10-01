'use client';

import { useEffect, useState } from 'react';
import { Badge, Button, Card, ErrorBox, Field, formatDate, inputClass, PageHeader, useLoad, useReasonPrompt } from '@/components/ui';
import { adminFetch } from '@/lib/api';

interface ConfigDoc {
  minSupportedVersion: number;
  maintenance: { enabled: boolean; message: string };
  goal: {
    mlPerKg: number;
    defaultMl: number;
    activityMl: Record<'LOW' | 'MODERATE' | 'HIGH', number>;
    climateMl: Record<'COOL' | 'TEMPERATE' | 'HOT' | 'VERY_HOT', number>;
    exerciseMlPerMin: number;
    pregnancyMl: number;
    breastfeedingMl: number;
    minMl: number;
    maxMl: number;
  };
  reminders: { snoozeMinutes: number };
}

/** For configs published before these fields existed (the server fills in the same values). */
const DEFAULT_EXTRAS = { exerciseMlPerMin: 10, pregnancyMl: 300, breastfeedingMl: 700, minMl: 1200, maxMl: 5000 };

interface Version {
  id: string;
  doc: ConfigDoc;
  note: string | null;
  createdAt: string;
  createdBy: string | null;
  publishedAt: string | null;
  publishedBy: string | null;
}

interface ConfigState {
  liveId: string | null;
  versions: Version[];
}

function NumberInput({ value, onChange }: { value: number; onChange: (v: number) => void }) {
  return <input type="number" value={value} onChange={(e) => onChange(Number(e.target.value))} className={inputClass} />;
}

export default function ConfigPage() {
  const { data, error, reload, setData } = useLoad(() => adminFetch<ConfigState>('/config'));
  const [doc, setDoc] = useState<ConfigDoc | null>(null);
  const [note, setNote] = useState('');
  const [message, setMessage] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const { ask, dialog } = useReasonPrompt();
  const live = data?.versions.find((v) => v.id === data.liveId) ?? null;

  // Start editing from the live config.
  useEffect(() => {
    if (live && !doc) setDoc(structuredClone(live.doc));
  }, [live, doc]);

  const set = (fn: (d: ConfigDoc) => void) => setDoc((d) => {
    if (!d) return d;
    const next = structuredClone(d);
    fn(next);
    return next;
  });

  async function save() {
    try {
      await adminFetch('/config/versions', { method: 'POST', body: JSON.stringify({ doc, note }) });
      setNote('');
      setActionError(null);
      setMessage('Saved. Phones keep the live version until you publish this one below.');
      await reload();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Could not save');
    }
  }

  async function publish(v: Version) {
    const rollback = data && live && Number(v.id) < Number(live.id);
    const reason = await ask(rollback ? `Roll back to version ${v.id}?` : `Publish version ${v.id} to all phones?`, {
      detail: 'Phones pick it up the next time they open the app.',
    });
    if (!reason) return;
    try {
      setData(await adminFetch<ConfigState>('/config/publish', { method: 'POST', body: JSON.stringify({ versionId: v.id, reason }) }));
      setActionError(null);
      setMessage(`Version ${v.id} is live.`);
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Could not publish');
    }
  }

  return (
    <div className="max-w-5xl">
      <PageHeader title="App config">
        Settings the app reads without a release. Saving creates a new version; phones only see it after you publish. Publishing an
        older version rolls back.
      </PageHeader>
      <ErrorBox error={error ?? actionError} />
      {message && <p className="mb-4 rounded-lg bg-green-50 p-3 text-sm text-green-800">{message}</p>}
      {doc && (
        <Card className="space-y-6">
          <section className="grid gap-4 md:grid-cols-2">
            <Field label="Minimum supported version" hint="Version code. Older builds show a 'Please update' screen.">
              <NumberInput value={doc.minSupportedVersion} onChange={(v) => set((d) => void (d.minSupportedVersion = v))} />
            </Field>
            <Field label="Snooze length (minutes)">
              <NumberInput value={doc.reminders.snoozeMinutes} onChange={(v) => set((d) => void (d.reminders.snoozeMinutes = v))} />
            </Field>
            <Field label="Maintenance banner" hint="Shown at the top of the home screen while on.">
              <label className="mb-2 flex items-center gap-2 text-sm">
                <input type="checkbox" checked={doc.maintenance.enabled} onChange={(e) => set((d) => void (d.maintenance.enabled = e.target.checked))} />
                Show the banner
              </label>
              <input
                value={doc.maintenance.message}
                placeholder="Syncing is paused until 5 PM. Your water is saved on your phone."
                onChange={(e) => set((d) => void (d.maintenance.message = e.target.value))}
                className={inputClass}
              />
            </Field>
          </section>
          <section>
            <h2 className="mb-2 font-medium text-slate-900">Daily goal formula</h2>
            <p className="mb-3 text-sm text-slate-600">
              Body (¾ from weight × ml per kg, adjusted for age and for BMI over 30; ¼ from a reference for sex and age) + the kind of day +
              exercise minutes × ml per minute + climate + pregnancy or breastfeeding, kept between the minimum and maximum. The default is used
              when nothing is known. People who set their own goal keep it. Details: android/core/mood/GoalCalculator.kt.
            </p>
            <div className="grid gap-4 md:grid-cols-4">
              <Field label="ml per kg">
                <NumberInput value={doc.goal.mlPerKg} onChange={(v) => set((d) => void (d.goal.mlPerKg = v))} />
              </Field>
              <Field label="Default (no weight)">
                <NumberInput value={doc.goal.defaultMl} onChange={(v) => set((d) => void (d.goal.defaultMl = v))} />
              </Field>
              {(['LOW', 'MODERATE', 'HIGH'] as const).map((k) => (
                <Field key={k} label={`Activity ${k.toLowerCase()} +ml`}>
                  <NumberInput value={doc.goal.activityMl[k]} onChange={(v) => set((d) => void (d.goal.activityMl[k] = v))} />
                </Field>
              ))}
              {(['COOL', 'TEMPERATE', 'HOT', 'VERY_HOT'] as const).map((k) => (
                <Field key={k} label={`Climate ${k.toLowerCase().replace('_', ' ')} +ml`}>
                  <NumberInput value={doc.goal.climateMl[k]} onChange={(v) => set((d) => void (d.goal.climateMl[k] = v))} />
                </Field>
              ))}
              {(
                [
                  ['exerciseMlPerMin', 'Exercise ml per minute'],
                  ['pregnancyMl', 'Pregnancy +ml'],
                  ['breastfeedingMl', 'Breastfeeding +ml'],
                  ['minMl', 'Lowest goal ml'],
                  ['maxMl', 'Highest goal ml'],
                ] as const
              ).map(([k, label]) => (
                <Field key={k} label={label}>
                  <NumberInput value={doc.goal[k] ?? DEFAULT_EXTRAS[k]} onChange={(v) => set((d) => void (d.goal[k] = v))} />
                </Field>
              ))}
            </div>
          </section>
          <div className="flex flex-wrap items-end gap-2">
            <div className="min-w-64 flex-1">
              <Field label="Note (optional)">
                <input value={note} onChange={(e) => setNote(e.target.value)} placeholder="What changed and why" className={inputClass} />
              </Field>
            </div>
            <Button variant="ghost" onClick={() => live && setDoc(structuredClone(live.doc))}>
              Reset to live
            </Button>
            <Button variant="primary" onClick={save}>
              Save as new version
            </Button>
          </div>
        </Card>
      )}
      {data && (
        <section className="mt-8">
          <h2 className="mb-3 text-lg font-semibold text-slate-800">Versions</h2>
          <Card className="p-0">
            <ul className="divide-y divide-slate-100">
              {data.versions.map((v) => (
                <li key={v.id} className="flex flex-wrap items-center gap-3 px-5 py-3 text-sm">
                  <span className="font-mono text-slate-500">#{v.id}</span>
                  <div className="min-w-0 flex-1">
                    <div className="text-slate-800">{v.note ?? 'No note'}</div>
                    <div className="text-xs text-slate-500">
                      Saved {formatDate(v.createdAt)}
                      {v.createdBy && ` by ${v.createdBy}`}
                      {v.publishedAt && ` · published ${formatDate(v.publishedAt)}${v.publishedBy ? ` by ${v.publishedBy}` : ''}`}
                    </div>
                  </div>
                  <Button variant="ghost" onClick={() => setDoc(structuredClone(v.doc))}>
                    Edit a copy
                  </Button>
                  {v.id === data.liveId ? <Badge tone="green">Live</Badge> : <Button onClick={() => publish(v)}>Publish</Button>}
                </li>
              ))}
            </ul>
          </Card>
        </section>
      )}
      {dialog}
    </div>
  );
}
