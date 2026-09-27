/**
 * Display names friends see. Short, printable, and not rude; the moderation queue handles
 * what slips through (friends can report a name).
 */
const RUDE = /\b(fuck\w*|shit\w*|bitch\w*|cunt\w*|dick\w*|porn\w*|sex\w*|nazi\w*|rape\w*|slut\w*|whore\w*|chutiya\w*|madarchod\w*|bhenchod\w*|randi\w*)\b/i;

/** Returns why a name can't be used, or null when it's fine. */
export function checkName(raw: string): string | null {
  const name = raw.trim().replace(/\s+/g, ' ');
  if (name.length < 1 || name.length > 24) return 'Names are 1 to 24 characters';
  if (!/^[\p{L}\p{N} ._'-]+$/u.test(name)) return 'Use letters, numbers and spaces';
  if (RUDE.test(name)) return 'Please pick a friendlier name';
  return null;
}

export const cleanName = (raw: string) => raw.trim().replace(/\s+/g, ' ');
