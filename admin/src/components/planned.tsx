import { PageHeader } from './ui';

/** For sections the guide plans for a later phase, so nobody wonders whether they're broken. */
export function Planned({ title, phase, children }: { title: string; phase: string; children: React.ReactNode }) {
  return (
    <div className="max-w-3xl">
      <PageHeader title={title} />
      <div className="rounded-2xl border border-dashed border-slate-300 bg-white p-6 text-sm text-slate-600">
        <p className="font-medium text-slate-800">Coming in {phase}</p>
        <div className="mt-2 space-y-2">{children}</div>
      </div>
    </div>
  );
}
