'use client';

import { useState } from 'react';
import { Badge, Button, Card, ErrorBox, Field, formatDate, inputClass, PageHeader, useLoad, useReasonPrompt } from '@/components/ui';
import { adminFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';

interface Rules {
  userIds?: string[];
  countries?: string[];
  minAppVersion?: number;
  startsAt?: string;
}

interface Flag {
  key: string;
  description: string;
  enabled: boolean;
  rolloutPct: number;
  rules: Rules;
  updatedAt: string;
  updatedBy: string | null;
}

function describe(f: Flag) {
  if (!f.enabled) return 'Off for everyone';
  const who = [
    f.rules.countries?.length ? `in ${f.rules.countries.join(', ')}` : null,
    f.rules.minAppVersion ? `on app version ${f.rules.minAppVersion}+` : null,
    f.rules.startsAt ? `from ${new Date(f.rules.startsAt).toLocaleString()}` : null,
  ].filter(Boolean);
  const testers = f.rules.userIds?.length ? ` + ${f.rules.userIds.length} tester${f.rules.userIds.length > 1 ? 's' : ''}` : '';
  return `${f.rolloutPct}% of users${who.length ? ' ' + who.join(', ') : ''}${testers}`;
}

export default function FeaturesPage() {
  const { state } = useAuth();
  const canEdit = state.status === 'signed-in' && ['owner', 'admin'].includes(state.admin.role);
  const { data: flags, error, reload } = useLoad(() => adminFetch<Flag[]>('/flags'));
  const [editing, setEditing] = useState<Flag | 'new' | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const { ask, dialog } = useReasonPrompt();

  async function kill(f: Flag) {
    const reason = await ask(`Turn off "${f.key}" for everyone?`, { detail: 'Phones pick this up the next time they open the app.', danger: true });
    if (!reason) return;
    try {
      await adminFetch(`/flags/${f.key}`, { method: 'PATCH', body: JSON.stringify({ enabled: false, reason }) });
      setActionError(null);
      await reload();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Could not turn it off');
    }
  }

  return (
    <div className="max-w-5xl">
      <PageHeader title="Feature launches">
        Turn features on for testers, then a small share of users, then everyone. The app reads flags when it opens and every few
        hours, so no Play Store release is needed. Every change is saved in the audit log.
      </PageHeader>
      <ErrorBox error={error ?? actionError} />
      {canEdit && (
        <div className="mb-4">
          <Button variant="primary" onClick={() => setEditing('new')}>
            New flag
          </Button>
        </div>
      )}
      {editing && (
        <FlagEditor
          flag={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)}
          onSaved={async () => {
            setEditing(null);
            await reload();
          }}
        />
      )}
      <div className="space-y-3">
        {flags?.map((f) => (
          <Card key={f.key} className="flex flex-wrap items-start gap-4">
            <div className="min-w-0 flex-1">
              <div className="flex items-center gap-2">
                <span className="font-mono text-sm font-semibold text-slate-900">{f.key}</span>
                <Badge tone={f.enabled ? (f.rolloutPct === 100 ? 'green' : 'blue') : 'slate'}>{f.enabled ? (f.rolloutPct === 100 ? 'On' : 'Rolling out') : 'Off'}</Badge>
              </div>
              <p className="mt-1 text-sm text-slate-600">{f.description}</p>
              <p className="mt-1 text-sm text-slate-800">{describe(f)}</p>
              <p className="mt-1 text-xs text-slate-500">
                Changed {formatDate(f.updatedAt)}
                {f.updatedBy && ` by ${f.updatedBy}`}
              </p>
            </div>
            {canEdit && (
              <div className="flex gap-2">
                <Button onClick={() => setEditing(f)}>Edit</Button>
                {f.enabled && (
                  <Button variant="danger" onClick={() => kill(f)}>
                    Kill switch
                  </Button>
                )}
              </div>
            )}
          </Card>
        ))}
      </div>
      {dialog}
    </div>
  );
}

function FlagEditor({ flag, onClose, onSaved }: { flag: Flag | null; onClose: () => void; onSaved: () => Promise<void> }) {
  const [key, setKey] = useState(flag?.key ?? '');
  const [description, setDescription] = useState(flag?.description ?? '');
  const [enabled, setEnabled] = useState(flag?.enabled ?? false);
  const [rollout, setRollout] = useState(flag?.rolloutPct ?? 0);
  const [countries, setCountries] = useState(flag?.rules.countries?.join(', ') ?? '');
  const [minVersion, setMinVersion] = useState(flag?.rules.minAppVersion ? String(flag.rules.minAppVersion) : '');
  const [testers, setTesters] = useState(flag?.rules.userIds?.join('\n') ?? '');
  const [startsAt, setStartsAt] = useState(flag?.rules.startsAt ? flag.rules.startsAt.slice(0, 16) : '');
  const [error, setError] = useState<string | null>(null);
  const { ask, dialog } = useReasonPrompt();

  async function save() {
    const rules: Rules = {
      countries: countries.split(/[\s,]+/).filter(Boolean),
      userIds: testers.split(/[\s,]+/).filter(Boolean),
      ...(minVersion ? { minAppVersion: Number(minVersion) } : {}),
      ...(startsAt ? { startsAt: new Date(startsAt).toISOString() } : {}),
    };
    const reason = await ask(flag ? `Save changes to "${flag.key}"?` : `Create "${key}"?`);
    if (!reason) return;
    try {
      const body = JSON.stringify({ ...(flag ? {} : { key }), description, enabled, rolloutPct: rollout, rules, reason });
      await adminFetch(flag ? `/flags/${flag.key}` : '/flags', { method: flag ? 'PATCH' : 'POST', body });
      await onSaved();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not save');
    }
  }

  return (
    <Card className="mb-6 space-y-4 ring-2 ring-blue-200">
      <h2 className="text-lg font-semibold">{flag ? `Edit ${flag.key}` : 'New flag'}</h2>
      <ErrorBox error={error} />
      <div className="grid gap-4 md:grid-cols-2">
        {!flag && (
          <Field label="Key" hint="What the app checks, like shared_pond. Can't be changed later.">
            <input value={key} onChange={(e) => setKey(e.target.value)} className={inputClass} />
          </Field>
        )}
        <Field label="Description">
          <input value={description} onChange={(e) => setDescription(e.target.value)} className={inputClass} />
        </Field>
        <Field label={`Rollout: ${rollout}% of users`} hint="Raising it only adds users; the same people stay in.">
          <input type="range" min={0} max={100} value={rollout} onChange={(e) => setRollout(Number(e.target.value))} className="w-full" />
        </Field>
        <Field label="On">
          <label className="flex items-center gap-2 text-sm">
            <input type="checkbox" checked={enabled} onChange={(e) => setEnabled(e.target.checked)} />
            {enabled ? 'On for the people below' : 'Off for everyone (kill switch)'}
          </label>
        </Field>
        <Field label="Only in countries" hint="Two-letter codes, like IN, US. Empty means everywhere.">
          <input value={countries} onChange={(e) => setCountries(e.target.value)} className={inputClass} />
        </Field>
        <Field label="Minimum app version" hint="Version code. Older builds don't get the feature.">
          <input value={minVersion} onChange={(e) => setMinVersion(e.target.value.replace(/\D/g, ''))} className={inputClass} />
        </Field>
        <Field label="Start at" hint="Optional: stays off until then.">
          <input type="datetime-local" value={startsAt} onChange={(e) => setStartsAt(e.target.value)} className={inputClass} />
        </Field>
        <Field label="Testers" hint="User IDs (from Users), one per line. Always on for them, even at 0%.">
          <textarea value={testers} onChange={(e) => setTesters(e.target.value)} rows={3} className={`${inputClass} font-mono text-xs`} />
        </Field>
      </div>
      <div className="flex justify-end gap-2">
        <Button variant="ghost" onClick={onClose}>
          Cancel
        </Button>
        <Button variant="primary" onClick={save}>
          {flag ? 'Save' : 'Create'}
        </Button>
      </div>
      {dialog}
    </Card>
  );
}
