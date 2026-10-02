'use client';

import { useState } from 'react';
import { Badge, Button, Card, ErrorBox, Field, inputClass, PageHeader, useLoad } from '@/components/ui';
import { adminFetch } from '@/lib/api';

interface Pet {
  slug: string;
  kind: 'buddy' | 'decor';
  name: string;
  youngName: string | null;
  description: string;
  rarity: string;
  price: number;
  premiumOnly: boolean;
  active: boolean;
  evolvesAtStreak: number | null;
  sort: number;
  owners: number;
  activeUsers: number;
}

const RARITIES = ['common', 'rare', 'epic', 'legendary'];
const tone = (r: string) => (r === 'rare' ? 'blue' : r === 'epic' ? 'amber' : r === 'legendary' ? 'red' : 'green') as 'blue' | 'amber' | 'red' | 'green';

export default function PetsPage() {
  const { data: pets, error, reload } = useLoad(() => adminFetch<Pet[]>('/pets'));
  const [editing, setEditing] = useState<Pet | 'new' | null>(null);

  return (
    <div className="max-w-5xl">
      <PageHeader title="Pet catalog">
        Buddies and pond decorations people can get with Droplets (1 per glass, up to 12 a day, plus 5 for reaching the goal).
        Phones show a buddy drawn in code until its Rive file is published under Artwork. A new buddy or decoration also needs a
        drawing or Rive file in the app, so keep it hidden until then. Premium-only ones are adopted with Droplets too, but only by
        Premium users.
      </PageHeader>
      <ErrorBox error={error} />
      <div className="mb-4">
        <Button variant="primary" onClick={() => setEditing('new')}>
          New buddy or decoration
        </Button>
      </div>
      {editing && (
        <PetEditor
          pet={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)}
          onSaved={async () => {
            setEditing(null);
            await reload();
          }}
        />
      )}
      <Card className="overflow-x-auto p-0">
        <table className="w-full text-sm">
          <thead className="bg-slate-50 text-left text-xs text-slate-500">
            <tr>
              <th className="px-4 py-2 font-medium">Buddy</th>
              <th className="px-4 py-2 font-medium">Kind</th>
              <th className="px-4 py-2 font-medium">Rarity</th>
              <th className="px-4 py-2 text-right font-medium">Price</th>
              <th className="px-4 py-2 font-medium">Grows up</th>
              <th className="px-4 py-2 text-right font-medium">Owners</th>
              <th className="px-4 py-2 text-right font-medium">In their pond</th>
              <th className="px-4 py-2 font-medium">Status</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {pets?.map((p) => (
              <tr key={p.slug} className="border-t border-slate-100 align-top">
                <td className="px-4 py-2">
                  <div className="font-medium text-slate-900">
                    {p.name}
                    {p.youngName && <span className="font-normal text-slate-500"> (starts as {p.youngName})</span>}
                  </div>
                  <div className="font-mono text-xs text-slate-500">{p.slug}</div>
                  <div className="mt-1 max-w-sm text-xs text-slate-600">{p.description}</div>
                </td>
                <td className="px-4 py-2 text-slate-600">{p.kind === 'decor' ? 'Decoration' : 'Buddy'}</td>
                <td className="px-4 py-2">
                  <Badge tone={tone(p.rarity)}>{p.rarity}</Badge>
                </td>
                <td className="px-4 py-2 text-right tabular-nums">
                  {p.price === 0 ? 'Free' : `${p.price.toLocaleString()} 💧`}
                  {p.premiumOnly && (
                    <div>
                      <Badge tone="amber">Premium only</Badge>
                    </div>
                  )}
                </td>
                <td className="px-4 py-2">{p.evolvesAtStreak ? `${p.evolvesAtStreak}-day streak` : '—'}</td>
                <td className="px-4 py-2 text-right tabular-nums">{['koi', 'olli'].includes(p.slug) ? 'everyone' : p.owners.toLocaleString()}</td>
                <td className="px-4 py-2 text-right tabular-nums">{p.activeUsers.toLocaleString()}</td>
                <td className="px-4 py-2">{p.active ? <Badge tone="green">In the shop</Badge> : <Badge>Hidden</Badge>}</td>
                <td className="px-4 py-2 text-right">
                  <Button onClick={() => setEditing(p)}>Edit</Button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
    </div>
  );
}

function PetEditor({ pet, onClose, onSaved }: { pet: Pet | null; onClose: () => void; onSaved: () => Promise<void> }) {
  const [slug, setSlug] = useState(pet?.slug ?? '');
  const [kind, setKind] = useState<Pet['kind']>(pet?.kind ?? 'buddy');
  const [name, setName] = useState(pet?.name ?? '');
  const [youngName, setYoungName] = useState(pet?.youngName ?? '');
  const [description, setDescription] = useState(pet?.description ?? '');
  const [rarity, setRarity] = useState(pet?.rarity ?? 'common');
  const [price, setPrice] = useState(String(pet?.price ?? 200));
  const [evolves, setEvolves] = useState(pet?.evolvesAtStreak ? String(pet.evolvesAtStreak) : '');
  const [premiumOnly, setPremiumOnly] = useState(pet?.premiumOnly ?? false);
  const [active, setActive] = useState(pet?.active ?? false);
  const [sort, setSort] = useState(String(pet?.sort ?? 100));
  const [error, setError] = useState<string | null>(null);

  async function save() {
    const body = {
      ...(pet ? {} : { slug, kind }),
      name,
      youngName: youngName.trim() || null,
      description,
      rarity,
      price: Number(price),
      evolvesAtStreak: evolves ? Number(evolves) : null,
      premiumOnly,
      active,
      sort: Number(sort),
    };
    try {
      await adminFetch(pet ? `/pets/${pet.slug}` : '/pets', { method: pet ? 'PATCH' : 'POST', body: JSON.stringify(body) });
      await onSaved();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not save');
    }
  }

  return (
    <Card className="mb-6 space-y-4 ring-2 ring-blue-200">
      <h2 className="text-lg font-semibold">{pet ? `Edit ${pet.name}` : 'New buddy or decoration'}</h2>
      <ErrorBox error={error} />
      <div className="grid gap-4 md:grid-cols-2">
        {!pet && (
          <>
            <Field label="Slug" hint="Short id the app uses, like 'turtle'. Can't be changed later.">
              <input value={slug} onChange={(e) => setSlug(e.target.value.toLowerCase())} className={inputClass} />
            </Field>
            <Field label="Kind" hint="A buddy lives in the pond; a decoration is placed in it. Can't be changed later.">
              <select value={kind} onChange={(e) => setKind(e.target.value as Pet['kind'])} className={inputClass}>
                <option value="buddy">Buddy</option>
                <option value="decor">Decoration</option>
              </select>
            </Field>
          </>
        )}
        <Field label="Name">
          <input value={name} onChange={(e) => setName(e.target.value)} className={inputClass} />
        </Field>
        <Field label="Young name" hint="For buddies that grow up, e.g. Tadpole. Empty if it doesn't evolve.">
          <input value={youngName} onChange={(e) => setYoungName(e.target.value)} className={inputClass} />
        </Field>
        <Field label="Grows up at a streak of (days)" hint="Empty if it doesn't evolve.">
          <input value={evolves} onChange={(e) => setEvolves(e.target.value.replace(/\D/g, ''))} className={inputClass} />
        </Field>
        <Field label="Price (Droplets)">
          <input value={price} onChange={(e) => setPrice(e.target.value.replace(/\D/g, ''))} className={inputClass} />
        </Field>
        <Field label="Rarity">
          <select value={rarity} onChange={(e) => setRarity(e.target.value)} className={inputClass}>
            {RARITIES.map((r) => (
              <option key={r}>{r}</option>
            ))}
          </select>
        </Field>
        <Field label="Order in the shop" hint="Lower comes first.">
          <input value={sort} onChange={(e) => setSort(e.target.value.replace(/[^\d-]/g, ''))} className={inputClass} />
        </Field>
        <Field label="Description">
          <textarea value={description} onChange={(e) => setDescription(e.target.value)} rows={2} className={inputClass} />
        </Field>
        <div className="space-y-2 text-sm">
          <label className="flex items-center gap-2">
            <input type="checkbox" checked={active} onChange={(e) => setActive(e.target.checked)} /> In the shop (visible to users)
          </label>
          <label className="flex items-center gap-2">
            <input type="checkbox" checked={premiumOnly} onChange={(e) => setPremiumOnly(e.target.checked)} /> Premium only (still costs
            the Droplets above)
          </label>
        </div>
      </div>
      <div className="flex justify-end gap-2">
        <Button variant="ghost" onClick={onClose}>
          Cancel
        </Button>
        <Button variant="primary" onClick={save}>
          Save
        </Button>
      </div>
    </Card>
  );
}
