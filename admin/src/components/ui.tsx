'use client';

import { useCallback, useEffect, useRef, useState } from 'react';
import { cn } from '@/lib/utils';

export function PageHeader({ title, children }: { title: string; children?: React.ReactNode }) {
  return (
    <div className="mb-6">
      <h1 className="text-2xl font-semibold text-slate-900">{title}</h1>
      {children && <div className="mt-1 max-w-3xl text-sm text-slate-600">{children}</div>}
    </div>
  );
}

export function Card({ className, children }: { className?: string; children: React.ReactNode }) {
  return <div className={cn('rounded-2xl bg-white p-5 shadow-sm ring-1 ring-slate-200', className)}>{children}</div>;
}

export function ErrorBox({ error }: { error: string | null }) {
  if (!error) return null;
  return <p className="rounded-lg bg-red-50 p-3 text-sm text-red-700">{error}</p>;
}

type Variant = 'primary' | 'secondary' | 'danger' | 'ghost';

export function Button({
  variant = 'secondary',
  className,
  ...props
}: React.ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant }) {
  const styles: Record<Variant, string> = {
    primary: 'bg-blue-600 text-white hover:bg-blue-700 disabled:bg-slate-400',
    secondary: 'border border-slate-300 bg-white text-slate-800 hover:bg-slate-50 disabled:text-slate-400',
    danger: 'bg-red-600 text-white hover:bg-red-700 disabled:bg-slate-400',
    ghost: 'text-slate-600 hover:bg-slate-100 disabled:text-slate-400',
  };
  return <button className={cn('rounded-full px-4 py-1.5 text-sm font-medium', styles[variant], className)} {...props} />;
}

export function Field({ label, hint, children }: { label: string; hint?: string; children: React.ReactNode }) {
  return (
    <label className="block text-sm">
      <span className="font-medium text-slate-800">{label}</span>
      <div className="mt-1">{children}</div>
      {hint && <span className="mt-1 block text-xs text-slate-500">{hint}</span>}
    </label>
  );
}

export const inputClass = 'w-full rounded-lg border border-slate-300 px-3 py-1.5 text-sm focus:border-blue-500 focus:outline-none';

export function Badge({ tone = 'slate', children }: { tone?: 'slate' | 'green' | 'amber' | 'red' | 'blue'; children: React.ReactNode }) {
  const tones = {
    slate: 'bg-slate-100 text-slate-700',
    green: 'bg-green-100 text-green-800',
    amber: 'bg-amber-100 text-amber-800',
    red: 'bg-red-100 text-red-800',
    blue: 'bg-blue-100 text-blue-800',
  };
  return <span className={cn('inline-block rounded-full px-2 py-0.5 text-xs font-medium', tones[tone])}>{children}</span>;
}

/** Loads data on mount; `reload` refetches. Errors come back as readable text. */
export function useLoad<T>(load: () => Promise<T>, deps: unknown[] = []) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const run = useCallback(load, deps);
  const reload = useCallback(async () => {
    try {
      setData(await run());
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not load');
    }
  }, [run]);
  useEffect(() => {
    reload();
  }, [reload]);
  return { data, error, reload, setData };
}

export function formatDate(value: string | null | undefined) {
  return value ? new Date(value).toLocaleString() : '—';
}

/**
 * Asks why before a change that goes to the audit log. Resolves with the reason,
 * or null when cancelled.
 */
export function useReasonPrompt() {
  const [request, setRequest] = useState<{ title: string; detail?: string; danger?: boolean; resolve: (r: string | null) => void } | null>(null);
  const ask = useCallback(
    (title: string, opts: { detail?: string; danger?: boolean } = {}) =>
      new Promise<string | null>((resolve) => setRequest({ title, ...opts, resolve })),
    [],
  );
  const dialog = request ? (
    <ReasonDialog
      title={request.title}
      detail={request.detail}
      danger={request.danger}
      onDone={(reason) => {
        request.resolve(reason);
        setRequest(null);
      }}
    />
  ) : null;
  return { ask, dialog };
}

function ReasonDialog({ title, detail, danger, onDone }: { title: string; detail?: string; danger?: boolean; onDone: (reason: string | null) => void }) {
  const [reason, setReason] = useState('');
  const input = useRef<HTMLTextAreaElement>(null);
  useEffect(() => input.current?.focus(), []);
  const ok = reason.trim().length >= 3;
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-4" onClick={() => onDone(null)}>
      <form
        className="w-full max-w-md rounded-2xl bg-white p-6 shadow-xl"
        onClick={(e) => e.stopPropagation()}
        onSubmit={(e) => {
          e.preventDefault();
          if (ok) onDone(reason.trim());
        }}
      >
        <h2 className="text-lg font-semibold text-slate-900">{title}</h2>
        {detail && <p className="mt-1 text-sm text-slate-600">{detail}</p>}
        <Field label="Reason" hint="Saved in the audit log.">
          <textarea ref={input} value={reason} onChange={(e) => setReason(e.target.value)} rows={3} className={inputClass} />
        </Field>
        <div className="mt-4 flex justify-end gap-2">
          <Button type="button" variant="ghost" onClick={() => onDone(null)}>
            Cancel
          </Button>
          <Button type="submit" variant={danger ? 'danger' : 'primary'} disabled={!ok}>
            Confirm
          </Button>
        </div>
      </form>
    </div>
  );
}
