/** Moods the app knows (core/model Mood.kt), plus ANY for the sassy lines used after snoozes. */
export const MOODS = ['TIRED', 'HAPPY', 'FOOD_COMA', 'PLAYFUL', 'THIRSTY', 'DUSTY', 'PROUD', 'SLEEPY', 'CELEBRATING'] as const;
export const KINDS = ['reminder', 'sassy', 'bubble', 'sassy_bubble'] as const;
export type MessageKind = (typeof KINDS)[number];

/** Sassy kinds apply to every mood; the others are written per mood. */
export const isSassy = (kind: string) => kind === 'sassy' || kind === 'sassy_bubble';

/** Speech bubbles on the peeking pet fit about three short lines. */
export const MAX_LENGTH: Record<MessageKind, number> = { reminder: 140, sassy: 140, bubble: 40, sassy_bubble: 40 };

/**
 * Words that break the design rules: pets never suffer, and copy never shames the user.
 * A starting list; the reviewer still reads every line.
 */
const BANNED =
  /\b(die[sd]?|dying|dead|death|kill(s|ed|ing)?|sick|hurts?|faint(ed|ing)?|suffer\w*|starv\w*|fat|fatty|fattest|lazy|stupid|ugly|losers?|shame\w*|pathetic|disappoint\w*)\b/i;

/** The first word that breaks the copy rules, or null. Also used for campaign pushes. */
export function bannedWord(text: string): string | null {
  return BANNED.exec(text)?.[0]?.toLowerCase() ?? null;
}

/** Returns why a line can't be used, or null when it's fine. */
export function moderate(text: string, kind: MessageKind): string | null {
  const t = text.trim();
  if (!t) return 'Write the line first';
  if (t.length > MAX_LENGTH[kind]) return `Too long: ${kind.replace('_', ' ')} lines are at most ${MAX_LENGTH[kind]} characters`;
  const hit = BANNED.exec(t)?.[0];
  if (hit) return `"${hit.toLowerCase()}" breaks the rules: Olli never suffers and we never shame the user`;
  return null;
}
