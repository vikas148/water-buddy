'use client';

import Link from 'next/link';
import { useEffect, useState } from 'react';
import { Button, ErrorBox, Field, inputClass } from '@/components/ui';
import { adminFetch } from '@/lib/api';

/** Screens a notification can open in the app. */
export const LINKS: [string, string][] = [
  ['home', 'Home (the pond)'],
  ['shop', 'Shop'],
  ['premium', 'Premium plans'],
  ['collection', 'Collection'],
  ['friends', 'Friends'],
  ['stats', 'Stats'],
  ['pet', 'Play with the buddy'],
  ['more', 'More (settings)'],
];

export const MAX = { title: 60, body: 180 };

/** A group of users, as campaigns and the user list filters understand it. */
export interface Audience {
  countries?: string[];
  minAppVersion?: number;
  premium?: 'premium' | 'free';
  activeWithinDays?: number;
  inactiveForDays?: number;
  joinedWithinDays?: number;
  userIds?: string[];
}

export interface SentCampaign {
  id: string;
  kind: 'campaign' | 'direct';
  status: string;
  /** Why the last send didn't go through (it retries every few minutes). */
  lastError: string | null;
  sent: number;
  skipped: number;
  failed: number;
}

/** How the push looks on an Android phone. */
export function PushPreview({ title, body, channel = 'News and tips' }: { title: string; body: string; channel?: string }) {
  return (
    <div className="rounded-2xl bg-slate-800 p-3">
      <div className="rounded-xl bg-white p-3 shadow">
        <div className="flex items-center gap-1.5 text-[11px] text-slate-500">
          <span className="inline-block h-3.5 w-3.5 rounded-full bg-blue-500" />
          Water Buddy · now
        </div>
        <p className="mt-1 text-sm font-semibold text-slate-900">{title || 'Title'}</p>
        <p className="text-sm text-slate-700">{body || 'Your message'}</p>
      </div>
      <p className="mt-2 text-center text-[11px] text-slate-300">Shown as &quot;{channel}&quot;; quiet during their sleep hours</p>
    </div>
  );
}

/**
 * Write a notification and send it: to chosen people (a direct message, sent now, outside the weekly
 * limit) or to everyone matching an audience (a campaign: send now or keep as a draft to schedule).
 */
export function NotifyForm({
  target,
  onSent,
  onCancel,
}: {
  target: { kind: 'direct'; userIds: string[]; reachable: number } | { kind: 'audience'; audience: Audience; label: string };
  onSent: (c: SentCampaign) => void;
  onCancel?: () => void;
}) {
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [link, setLink] = useState('home');
  const [reach, setReach] = useState<{ willGet: number; reachable: number; matched: number } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirm, setConfirm] = useState(false);
  const [draft, setDraft] = useState<string | null>(null);
  const audienceKey = target.kind === 'audience' ? JSON.stringify(target.audience) : null;

  useEffect(() => {
    if (!audienceKey) return;
    adminFetch<{ matched: number; reachable: number; will_get: number }>('/campaigns/estimate', { method: 'POST', body: JSON.stringify({ audience: JSON.parse(audienceKey) }) })
      .then((e) => setReach({ willGet: e.will_get, reachable: e.reachable, matched: e.matched }))
      .catch((e) => setError(e instanceof Error ? e.message : 'Could not count'));
  }, [audienceKey]);

  const ready = title.trim().length > 0 && body.trim().length > 0;

  async function send(now: boolean) {
    setBusy(true);
    try {
      let result: SentCampaign;
      if (target.kind === 'direct') {
        result = await adminFetch<SentCampaign>('/users/notify', { method: 'POST', body: JSON.stringify({ userIds: target.userIds, title, body, link }) });
      } else {
        const created = await adminFetch<SentCampaign>('/campaigns', { method: 'POST', body: JSON.stringify({ title, body, link, audience: target.audience }) });
        if (!now) {
          setDraft(created.id);
          setBusy(false);
          return;
        }
        result = await adminFetch<SentCampaign>(`/campaigns/${created.id}/send`, { method: 'POST' });
      }
      setError(null);
      onSent(result);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not send');
    } finally {
      setBusy(false);
    }
  }

  const who =
    target.kind === 'direct'
      ? `${target.userIds.length} ${target.userIds.length === 1 ? 'person' : 'people'} (${target.reachable} can get pushes)`
      : reach
        ? `${reach.willGet.toLocaleString()} people (${target.label})`
        : 'Counting…';

  return (
    <div className="grid gap-5 md:grid-cols-[1fr_16rem]">
      <div className="space-y-3">
        <Field label={`Title (${title.length}/${MAX.title})`}>
          <input value={title} maxLength={MAX.title} onChange={(e) => setTitle(e.target.value)} className={inputClass} />
        </Field>
        <Field label={`Message (${body.length}/${MAX.body})`} hint="Kind and short. The buddy never suffers and we never shame anyone.">
          <textarea value={body} maxLength={MAX.body} onChange={(e) => setBody(e.target.value)} rows={3} className={inputClass} />
        </Field>
        <Field label="Tapping it opens">
          <select value={link} onChange={(e) => setLink(e.target.value)} className={inputClass}>
            {LINKS.map(([k, label]) => (
              <option key={k} value={k}>
                {label}
              </option>
            ))}
          </select>
        </Field>
        <p className="text-sm text-slate-700">
          To: <span className="font-medium">{who}</span>
        </p>
        {target.kind === 'audience' && reach && reach.reachable > reach.willGet && (
          <p className="text-xs text-slate-500">{reach.reachable - reach.willGet} others already had 2 campaigns this week and are skipped.</p>
        )}
        {target.kind === 'direct' && <p className="text-xs text-slate-500">A direct message: sent now, and not counted in the 2-campaigns-a-week limit.</p>}
        <ErrorBox error={error} />
        {draft ? (
          <p className="rounded-lg bg-green-50 p-3 text-sm text-green-800">
            Saved as a draft. Schedule or send it from{' '}
            <Link href="/campaigns" className="font-medium underline">
              Campaigns
            </Link>
            .
          </p>
        ) : confirm ? (
          <div className="flex flex-wrap items-center gap-2 rounded-lg bg-amber-50 p-3 text-sm text-amber-900">
            <span>Send to {who} now? This can&apos;t be undone.</span>
            <Button variant="primary" disabled={busy} onClick={() => send(true)}>
              Yes, send
            </Button>
            <Button variant="ghost" onClick={() => setConfirm(false)}>
              No
            </Button>
          </div>
        ) : (
          <div className="flex flex-wrap gap-2">
            <Button variant="primary" disabled={!ready || busy || (target.kind === 'audience' && !reach?.willGet)} onClick={() => setConfirm(true)}>
              Send now
            </Button>
            {target.kind === 'audience' && (
              <Button disabled={!ready || busy} onClick={() => send(false)}>
                Save as a campaign draft
              </Button>
            )}
            {onCancel && (
              <Button variant="ghost" onClick={onCancel}>
                Cancel
              </Button>
            )}
          </div>
        )}
      </div>
      <PushPreview title={title} body={body} channel={target.kind === 'direct' ? 'Messages from Water Buddy' : 'News and tips'} />
    </div>
  );
}

/** A modal around [NotifyForm]. */
export function NotifyDialog({ title, children, onClose }: { title: string; children: React.ReactNode; onClose: () => void }) {
  return (
    <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto bg-slate-900/40 p-4 pt-16" onClick={onClose}>
      <div className="w-full max-w-3xl rounded-2xl bg-white p-6 shadow-xl" onClick={(e) => e.stopPropagation()}>
        <div className="mb-4 flex items-start justify-between gap-4">
          <h2 className="text-lg font-semibold text-slate-900">{title}</h2>
          <button onClick={onClose} className="text-slate-500 hover:text-slate-800" aria-label="Close">
            ✕
          </button>
        </div>
        {children}
      </div>
    </div>
  );
}

const regionNames = typeof Intl !== 'undefined' && 'DisplayNames' in Intl ? new Intl.DisplayNames(['en'], { type: 'region' }) : null;

/** "🇮🇳 India" from "IN"; "Unknown" when the phone didn't say. */
export function countryLabel(code: string | null | undefined) {
  if (!code || code === '??' || !/^[A-Za-z]{2}$/.test(code)) return 'Unknown';
  const upper = code.toUpperCase();
  const flag = String.fromCodePoint(...[...upper].map((c) => 127397 + c.charCodeAt(0)));
  let name = upper;
  try {
    name = regionNames?.of(upper) ?? upper;
  } catch {
    // not a known region
  }
  return `${flag} ${name}`;
}
