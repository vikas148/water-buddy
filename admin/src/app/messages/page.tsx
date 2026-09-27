'use client';

import { useState } from 'react';
import { Badge, Button, Card, ErrorBox, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';

interface Line {
  id: string;
  species: string;
  mood: string;
  locale: string;
  kind: string;
  text: string;
  weight: number;
  active: boolean;
  updatedBy: string | null;
}

const KINDS = [
  { key: 'reminder', label: 'Reminders', hint: 'The text of reminder notifications, per mood. Up to 140 characters.' },
  { key: 'sassy', label: 'After snoozes', hint: 'Used instead after the user snoozes; picked in order, getting sassier. Up to 140 characters.' },
  { key: 'bubble', label: 'Speech bubbles', hint: 'What the peeking Olli says over other apps, per mood. Up to 40 characters.' },
  { key: 'sassy_bubble', label: 'Bubbles after snoozes', hint: 'Speech bubbles after a snooze. Up to 40 characters.' },
];
const MOODS = ['TIRED', 'HAPPY', 'FOOD_COMA', 'PLAYFUL', 'THIRSTY', 'DUSTY', 'PROUD', 'SLEEPY', 'CELEBRATING'];
const LANGUAGES = [
  { code: 'en', label: 'English' },
  { code: 'hi', label: 'Hindi' },
];
const moodLabel = (m: string) => m.charAt(0) + m.slice(1).toLowerCase().replace('_', ' ');

export default function MessagesPage() {
  const [kind, setKind] = useState('reminder');
  const [locale, setLocale] = useState('en');
  const { data, error, reload } = useLoad(() => adminFetch<Line[]>(`/messages?species=olli&kind=${kind}&locale=${locale}`), [kind, locale]);
  const sassy = kind.startsWith('sassy');
  const groups = sassy ? ['ANY'] : MOODS;
  const current = KINDS.find((k) => k.key === kind)!;

  return (
    <div className="max-w-5xl">
      <PageHeader title="Message packs">
        Olli&apos;s lines. Phones get changes the next time they open the app; lines missing here fall back to the ones built into the
        app. Keep it kind: Olli never suffers and we never shame the user. Weight makes a line come up more often (0 = never).
      </PageHeader>
      <div className="mb-4 flex flex-wrap gap-2">
        {KINDS.map((k) => (
          <Button key={k.key} variant={k.key === kind ? 'primary' : 'secondary'} onClick={() => setKind(k.key)}>
            {k.label}
          </Button>
        ))}
        <select value={locale} onChange={(e) => setLocale(e.target.value)} className="ml-auto rounded-full border border-slate-300 px-3 py-1.5 text-sm">
          {LANGUAGES.map((l) => (
            <option key={l.code} value={l.code}>
              {l.label}
            </option>
          ))}
        </select>
      </div>
      <p className="mb-4 text-sm text-slate-600">{current.hint}</p>
      <ErrorBox error={error} />
      {!data && !error && <p className="text-slate-500">Loading…</p>}
      {data && (
        <div className="space-y-4">
          {groups.map((mood) => (
            <Card key={mood}>
              <h2 className="mb-2 font-medium text-slate-900">{sassy ? 'Any mood' : moodLabel(mood)}</h2>
              <ul className="divide-y divide-slate-100">
                {data.filter((l) => l.mood === mood).map((l) => (
                  <LineRow key={l.id} line={l} onChange={reload} />
                ))}
              </ul>
              <NewLine kind={kind} mood={mood} locale={locale} onAdded={reload} />
            </Card>
          ))}
        </div>
      )}
    </div>
  );
}

function LineRow({ line, onChange }: { line: Line; onChange: () => Promise<void> }) {
  const [text, setText] = useState(line.text);
  const [weight, setWeight] = useState(line.weight);
  const [error, setError] = useState<string | null>(null);
  const dirty = text !== line.text || weight !== line.weight;

  async function save(patch: Partial<Line>) {
    try {
      await adminFetch(`/messages/${line.id}`, { method: 'PATCH', body: JSON.stringify(patch) });
      setError(null);
      await onChange();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not save');
    }
  }

  async function remove() {
    if (!confirm(`Delete "${line.text}"?`)) return;
    try {
      await adminFetch(`/messages/${line.id}`, { method: 'DELETE' });
      await onChange();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not delete');
    }
  }

  return (
    <li className="py-2">
      <div className="flex flex-wrap items-center gap-2">
        <input value={text} onChange={(e) => setText(e.target.value)} className={`${inputClass} min-w-64 flex-1 ${line.active ? '' : 'text-slate-400 line-through'}`} />
        <label className="flex items-center gap-1 text-xs text-slate-500">
          Weight
          <input type="number" min={0} max={10} value={weight} onChange={(e) => setWeight(Number(e.target.value))} className="w-14 rounded-lg border border-slate-300 px-2 py-1 text-sm" />
        </label>
        {dirty && (
          <Button variant="primary" onClick={() => save({ text, weight })}>
            Save
          </Button>
        )}
        <Button variant="ghost" onClick={() => save({ active: !line.active })}>
          {line.active ? 'Turn off' : 'Turn on'}
        </Button>
        <Button variant="ghost" onClick={remove}>
          Delete
        </Button>
        {!line.active && <Badge>Off</Badge>}
      </div>
      {error && <p className="mt-1 text-sm text-red-700">{error}</p>}
    </li>
  );
}

function NewLine({ kind, mood, locale, onAdded }: { kind: string; mood: string; locale: string; onAdded: () => Promise<void> }) {
  const [text, setText] = useState('');
  const [error, setError] = useState<string | null>(null);

  async function add(e: React.FormEvent) {
    e.preventDefault();
    try {
      await adminFetch('/messages', { method: 'POST', body: JSON.stringify({ species: 'olli', kind, mood, locale, text }) });
      setText('');
      setError(null);
      await onAdded();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not add');
    }
  }

  return (
    <form onSubmit={add} className="mt-2">
      <div className="flex gap-2">
        <input value={text} onChange={(e) => setText(e.target.value)} placeholder="Add a line…" className={inputClass} />
        <Button type="submit" disabled={!text.trim()}>
          Add
        </Button>
      </div>
      {error && <p className="mt-1 text-sm text-red-700">{error}</p>}
    </form>
  );
}
