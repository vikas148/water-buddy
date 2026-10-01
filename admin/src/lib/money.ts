/** An amount per currency in micros (as Google Play reports prices), and its US dollar total when every rate is known. */
export interface Money {
  byCurrency: Record<string, number>;
  usd: number | null;
}

/** "₹1,299" from micros; "?" is an order whose currency wasn't reported. */
export function formatMicros(micros: number | null | undefined, currency: string | null | undefined, digits = 0) {
  if (micros == null) return '—';
  const value = micros / 1e6;
  if (!currency || currency === '?') return value.toLocaleString(undefined, { maximumFractionDigits: digits });
  try {
    return new Intl.NumberFormat(undefined, { style: 'currency', currency, minimumFractionDigits: digits, maximumFractionDigits: digits }).format(value);
  } catch {
    return `${value.toLocaleString(undefined, { maximumFractionDigits: digits })} ${currency}`;
  }
}

/**
 * One currency: shown in it. Several: the US dollar total when rates are set, otherwise each one.
 * `secondary` is the dollar estimate under a single non-dollar currency.
 */
export function formatMoney(m: Money | null | undefined, digits = 0): { primary: string; secondary: string | null } {
  if (!m) return { primary: '—', secondary: null };
  const entries = Object.entries(m.byCurrency);
  if (entries.length === 0) return { primary: formatMicros(0, Object.keys(m.byCurrency)[0] ?? 'USD', digits), secondary: null };
  if (entries.length === 1) {
    const [currency, micros] = entries[0];
    const secondary = m.usd != null && currency !== 'USD' ? `≈ ${formatMicros(m.usd, 'USD', digits)}` : null;
    return { primary: formatMicros(micros, currency, digits), secondary };
  }
  if (m.usd != null) return { primary: formatMicros(m.usd, 'USD', digits), secondary: entries.map(([c, v]) => formatMicros(v, c, digits)).join(' + ') };
  return { primary: entries.map(([c, v]) => formatMicros(v, c, digits)).join(' + '), secondary: 'Add exchange rates for a total' };
}

export const moneyText = (m: Money | null | undefined, digits = 0) => formatMoney(m, digits).primary;
