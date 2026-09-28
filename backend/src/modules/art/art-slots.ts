/**
 * The artwork the app knows how to use. Keys are shared with the Android app
 * (core/data ArtSlots.kt); sizes and names follow docs/design/artist-brief.md.
 * Adding a slot here makes it appear in the admin panel; the app ignores keys it doesn't know.
 */
export type ArtKind = 'riv' | 'png' | 'webp';

export interface ArtSlot {
  key: string;
  group: string;
  label: string;
  description: string;
  kinds: ArtKind[];
  maxBytes: number;
  /** Recommended pixel size for images; uploads of another size are accepted but flagged. */
  size?: { width: number; height: number };
}

const MB = 1024 * 1024;
const avatar = (mood: string, label: string): ArtSlot => ({
  key: `olli.avatar.${mood}`,
  group: 'Notification pictures',
  label,
  description: `Olli's face in reminder notifications when ${label.toLowerCase()}. Transparent background.`,
  kinds: ['png', 'webp'],
  maxBytes: 1 * MB,
  size: { width: 192, height: 192 },
});
/** Pond themes: "default" is the free spring pond, the others are Premium (app: PondTheme). */
const POND_THEMES: [string, string][] = [
  ['default', 'Default'],
  ['blossom', 'Cherry blossom'],
  ['autumn', 'Autumn'],
  ['winter', 'Winter'],
];
const POND_LAYERS: [string, string, string][] = [
  ['sky', 'Sky', 'Back layer: sky and sun. Full screen.'],
  ['far', 'Hills and waterfall', 'Middle layer behind the water. Transparent where the sky shows.'],
  ['water', 'Water', 'The pond water. The app moves it up as the user drinks. Transparent above the surface.'],
  ['front', 'Plants in front', 'Lily pads and plants in front of Olli. Transparent elsewhere.'],
];
/** A theme's art is used only once at least one of its layers is live; missing layers are drawn. */
const pondTheme = ([theme, themeLabel]: [string, string]): ArtSlot[] =>
  POND_LAYERS.map(([layer, label, description]) => ({
    key: `pond.${theme}.${layer}`,
    group: `Pond scene (${themeLabel})`,
    label,
    description,
    kinds: ['png', 'webp'],
    maxBytes: 4 * MB,
    size: { width: 1080, height: 2340 },
  }));

/** Collection buddies: same artboard, state machine and inputs as Olli (see the artist brief). */
function buddy(slug: string, name: string, note = ''): ArtSlot[] {
  return [
    {
      key: `buddy.${slug}.rive`,
      group: 'Buddies (collection)',
      label: `${name} (Rive)`,
      description: `Rive file for ${name}, with the "Olli" artboard and state machine names like Olli's file. ${note}`.trim(),
      kinds: ['riv'],
      maxBytes: 3 * MB,
    },
  ];
}

export const ART_SLOTS: ArtSlot[] = [
  {
    key: 'olli.rive',
    group: 'Olli',
    label: 'Olli character (Rive)',
    description: 'Rive file with the "Olli" and "OlliPeek" artboards and state machines from the artist brief.',
    kinds: ['riv'],
    maxBytes: 3 * MB,
  },
  avatar('thirsty', 'Thirsty'),
  avatar('happy', 'Happy'),
  avatar('sleepy', 'Sleepy'),
  ...POND_THEMES.flatMap(pondTheme),
  ...buddy('froggy', 'Froggy', 'Starts as a tadpole: use a boolean input "grownUp" in the state machine for the frog.'),
  ...buddy('bunny', 'Bunny'),
  ...buddy('kitten', 'Kitten'),
  ...buddy('duckling', 'Ducky', 'Starts as a duckling: use a boolean input "grownUp" in the state machine for the duck.'),
  ...buddy('axolotl', 'Axolotl'),
  ...buddy('koi', 'Koi'),
];

export const SLOTS_BY_KEY = new Map(ART_SLOTS.map((s) => [s.key, s]));

export const CONTENT_TYPES: Record<ArtKind, string> = {
  riv: 'application/octet-stream',
  png: 'image/png',
  webp: 'image/webp',
};

export interface Sniffed {
  kind: ArtKind;
  width?: number;
  height?: number;
}

/** Identifies the file from its bytes (never the name or declared type) and reads image size. */
export function sniff(b: Buffer): Sniffed | null {
  if (b.length >= 24 && b.readUInt32BE(0) === 0x89504e47 && b.readUInt32BE(4) === 0x0d0a1a0a) {
    return { kind: 'png', width: b.readUInt32BE(16), height: b.readUInt32BE(20) };
  }
  if (b.length >= 30 && b.toString('ascii', 0, 4) === 'RIFF' && b.toString('ascii', 8, 12) === 'WEBP') {
    const chunk = b.toString('ascii', 12, 16);
    if (chunk === 'VP8X') return { kind: 'webp', width: 1 + b.readUIntLE(24, 3), height: 1 + b.readUIntLE(27, 3) };
    if (chunk === 'VP8 ') return { kind: 'webp', width: b.readUInt16LE(26) & 0x3fff, height: b.readUInt16LE(28) & 0x3fff };
    if (chunk === 'VP8L') {
      const [b0, b1, b2, b3] = [b[21], b[22], b[23], b[24]];
      return {
        kind: 'webp',
        width: 1 + (((b1 & 0x3f) << 8) | b0),
        height: 1 + (((b3 & 0x0f) << 10) | (b2 << 2) | ((b1 & 0xc0) >> 6)),
      };
    }
    return { kind: 'webp' };
  }
  if (b.length >= 4 && b.toString('ascii', 0, 4) === 'RIVE') return { kind: 'riv' };
  return null;
}
