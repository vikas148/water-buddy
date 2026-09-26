'use client';

import { useRive, useStateMachineInput } from '@rive-app/react-canvas';
import { useCallback, useEffect, useState } from 'react';
import { adminFetch, assetUrl } from '@/lib/api';

interface ArtVersion {
  id: string;
  slot: string;
  url: string;
  sha256: string;
  contentType: string;
  sizeBytes: number;
  width: number | null;
  height: number | null;
  originalName: string | null;
  uploadedBy: string | null;
  createdAt: string;
}

interface ArtSlot {
  key: string;
  group: string;
  label: string;
  description: string;
  kinds: ('riv' | 'png' | 'webp')[];
  maxBytes: number;
  size?: { width: number; height: number };
  liveVersionId: string | null;
  publishedAt: string | null;
  versions: ArtVersion[];
}

/** Same order and values as the "mood" input in docs/design/artist-brief.md. */
const MOODS = ['Happy', 'Thirsty', 'Tired', 'Food coma', 'Playful', 'Proud', 'Sleepy', 'Dusty', 'Celebrating'];

export default function ArtworkPage() {
  const [slots, setSlots] = useState<ArtSlot[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setSlots(await adminFetch<ArtSlot[]>('/art'));
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not load artwork');
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const groups = slots ? [...new Set(slots.map((s) => s.group))] : [];

  return (
    <div className="max-w-6xl">
      <h1 className="text-2xl font-semibold text-slate-900">Artwork</h1>
      <p className="mt-1 max-w-3xl text-sm text-slate-600">
        Upload art from the artist and publish it. Phones download new art in the background, usually by their next app
        start. A slot with nothing published uses the art built into the app. See{' '}
        <span className="font-mono text-xs">docs/design/artist-brief.md</span> for what each file must contain.
      </p>
      {error && <p className="mt-4 rounded-lg bg-red-50 p-3 text-sm text-red-700">{error}</p>}
      {!slots && !error && <p className="mt-6 text-slate-500">Loading…</p>}
      {groups.map((group) => (
        <section key={group} className="mt-8">
          <h2 className="mb-3 text-lg font-semibold text-slate-800">{group}</h2>
          <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
            {slots!.filter((s) => s.group === group).map((slot) => (
              <SlotCard key={slot.key} slot={slot} onChange={load} />
            ))}
          </div>
        </section>
      ))}
    </div>
  );
}

function SlotCard({ slot, onChange }: { slot: ArtSlot; onChange: () => Promise<void> }) {
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [showHistory, setShowHistory] = useState(false);
  const live = slot.versions.find((v) => v.id === slot.liveVersionId) ?? null;
  const isRive = slot.kinds.includes('riv');

  async function run(label: string, action: () => Promise<unknown>) {
    setBusy(label);
    setError(null);
    try {
      await action();
      await onChange();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Something went wrong');
    } finally {
      setBusy(null);
    }
  }

  function upload(file: File) {
    const form = new FormData();
    form.append('file', file);
    run('Uploading…', () => adminFetch(`/art/${slot.key}/versions`, { method: 'POST', body: form }));
  }

  function publish(v: ArtVersion) {
    if (!confirm(`Publish this version of "${slot.label}" to all users?`)) return;
    run('Publishing…', () => adminFetch(`/art/${slot.key}/publish`, { method: 'POST', body: JSON.stringify({ versionId: v.id }) }));
  }

  function unpublish() {
    if (!confirm(`Stop using this art? Phones go back to the built-in "${slot.label}".`)) return;
    run('Unpublishing…', () => adminFetch(`/art/${slot.key}/live`, { method: 'DELETE' }));
  }

  const spec = [
    slot.kinds.map((k) => k.toUpperCase()).join(' or '),
    slot.size && `${slot.size.width}×${slot.size.height}`,
    `up to ${slot.maxBytes >= 1024 * 1024 ? `${slot.maxBytes / 1024 / 1024} MB` : `${slot.maxBytes / 1024} KB`}`,
  ].filter(Boolean).join(' · ');

  return (
    <div className="flex flex-col rounded-2xl bg-white p-4 shadow-sm ring-1 ring-slate-200">
      <div className="flex items-start justify-between gap-2">
        <div>
          <h3 className="font-medium text-slate-900">{slot.label}</h3>
          <p className="text-xs text-slate-500">{spec}</p>
        </div>
        <span className={`shrink-0 rounded-full px-2 py-0.5 text-xs font-medium ${live ? 'bg-green-100 text-green-800' : 'bg-slate-100 text-slate-600'}`}>
          {live ? 'Live' : 'Built-in art'}
        </span>
      </div>
      <p className="mt-2 text-sm text-slate-600">{slot.description}</p>

      <div className="mt-3 flex min-h-40 items-center justify-center rounded-xl bg-[repeating-conic-gradient(#f1f5f9_0%_25%,#fff_0%_50%)] bg-[length:16px_16px] p-2">
        {live ? (
          isRive ? <RivePreview key={live.id} src={assetUrl(live.url)} /> : <img src={assetUrl(live.url)} alt={`${slot.label} (live)`} className="max-h-56 object-contain" />
        ) : (
          <span className="text-sm text-slate-400">Nothing published</span>
        )}
      </div>

      {error && <p className="mt-3 rounded-lg bg-red-50 p-2 text-sm text-red-700">{error}</p>}

      <div className="mt-3 flex flex-wrap items-center gap-2">
        <label className={`cursor-pointer rounded-full px-4 py-1.5 text-sm font-medium text-white ${busy ? 'bg-slate-400' : 'bg-blue-600 hover:bg-blue-700'}`}>
          {busy ?? 'Upload new version'}
          <input
            type="file"
            className="hidden"
            disabled={!!busy}
            accept={slot.kinds.map((k) => (k === 'riv' ? '.riv' : `image/${k}`)).join(',')}
            onChange={(e) => {
              const file = e.target.files?.[0];
              e.target.value = '';
              if (file) upload(file);
            }}
          />
        </label>
        {live && (
          <button onClick={unpublish} disabled={!!busy} className="rounded-full px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-100">
            Unpublish
          </button>
        )}
        {slot.versions.length > 0 && (
          <button onClick={() => setShowHistory((s) => !s)} className="ml-auto text-sm text-blue-700 hover:underline">
            {showHistory ? 'Hide' : 'Versions'} ({slot.versions.length})
          </button>
        )}
      </div>

      {showHistory && (
        <ul className="mt-3 divide-y divide-slate-100 border-t border-slate-100">
          {slot.versions.map((v) => (
            <VersionRow key={v.id} version={v} slot={slot} isLive={v.id === slot.liveVersionId} busy={!!busy} onPublish={() => publish(v)} />
          ))}
        </ul>
      )}
    </div>
  );
}

function VersionRow({ version: v, slot, isLive, busy, onPublish }: { version: ArtVersion; slot: ArtSlot; isLive: boolean; busy: boolean; onPublish: () => void }) {
  const wrongSize = slot.size && v.width !== null && (v.width !== slot.size.width || v.height !== slot.size.height);
  return (
    <li className="flex items-center gap-3 py-2 text-sm">
      {v.contentType.startsWith('image/') ? (
        <img src={assetUrl(v.url)} alt="" className="h-10 w-10 rounded bg-slate-100 object-contain" />
      ) : (
        <span className="flex h-10 w-10 items-center justify-center rounded bg-slate-100 text-xs font-semibold text-slate-600">RIV</span>
      )}
      <div className="min-w-0 flex-1">
        <div className="truncate text-slate-800" title={v.originalName ?? v.sha256}>{v.originalName ?? v.sha256.slice(0, 12)}</div>
        <div className="text-xs text-slate-500">
          {new Date(v.createdAt).toLocaleString()} · {Math.round(v.sizeBytes / 1024)} KB
          {v.width !== null && ` · ${v.width}×${v.height}`}
          {v.uploadedBy && ` · ${v.uploadedBy}`}
        </div>
        {wrongSize && <div className="text-xs text-amber-700">Expected {slot.size!.width}×{slot.size!.height}; it may look stretched or blurry.</div>}
      </div>
      {isLive ? (
        <span className="text-xs font-medium text-green-700">Live</span>
      ) : (
        <button onClick={onPublish} disabled={busy} className="rounded-full border border-slate-300 px-3 py-1 text-xs hover:bg-slate-50">
          Publish
        </button>
      )}
    </li>
  );
}

/** Plays the uploaded Rive file with the app's state machine, so moods can be checked before users see them. */
function RivePreview({ src }: { src: string }) {
  const [mood, setMood] = useState(0);
  const [loadError, setLoadError] = useState(false);
  const { rive, RiveComponent } = useRive({
    src,
    artboard: 'Olli',
    stateMachines: 'Olli',
    autoplay: true,
    onLoadError: () => setLoadError(true),
  });
  const moodInput = useStateMachineInput(rive, 'Olli', 'mood');

  useEffect(() => {
    if (moodInput) moodInput.value = mood;
  }, [moodInput, mood]);

  if (loadError) {
    return <p className="p-4 text-center text-sm text-red-700">Couldn&apos;t load the &quot;Olli&quot; artboard with the &quot;Olli&quot; state machine. Check the names in the artist brief.</p>;
  }
  return (
    <div className="flex flex-col items-center gap-2">
      <div className="h-48 w-48">
        <RiveComponent />
      </div>
      <select value={mood} onChange={(e) => setMood(Number(e.target.value))} className="rounded-lg border border-slate-300 px-2 py-1 text-sm">
        {MOODS.map((m, i) => (
          <option key={m} value={i}>{i} · {m}</option>
        ))}
      </select>
      {rive && !moodInput && <p className="text-xs text-amber-700">No &quot;mood&quot; input found in the state machine.</p>}
    </div>
  );
}
