/**
 * Formats de l'interface connectée (SPEC-00-socle.md §7) : français, fuseau Europe/Paris partout. Fonctions pures,
 * testées (format.spec.ts) ; les composants (ea-money…) ne font que les appeler.
 */

const TZ = 'Europe/Paris';

const DAY = new Intl.DateTimeFormat('fr-FR', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
  timeZone: TZ,
});
const NUMERIC_DAY = new Intl.DateTimeFormat('fr-FR', {
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  timeZone: TZ,
});
const TIME = new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit', timeZone: TZ });

/** « 28 déc. 2026 » (listes). */
export function dateShort(iso: string): string {
  return DAY.format(new Date(iso));
}

/** « 28/12/2026 à 15:04 » (détail). */
export function dateTime(iso: string): string {
  const d = new Date(iso);
  return `${NUMERIC_DAY.format(d)} à ${TIME.format(d)}`;
}

/**
 * Relatif sous 7 jours (« il y a 3 h », « dans 5 min »), date courte au-delà. La date exacte va en info-bulle
 * (dateTime).
 */
export function dateRelative(iso: string, now: number = Date.now()): string {
  const diff = Date.parse(iso) - now;
  const abs = Math.abs(diff);
  const minute = 60_000;
  const hour = 60 * minute;
  const day = 24 * hour;
  if (abs >= 7 * day) return dateShort(iso);
  if (abs < minute) return 'à l’instant';
  const [n, unit] =
    abs < hour
      ? [Math.floor(abs / minute), 'min']
      : abs < day
        ? [Math.floor(abs / hour), 'h']
        : [Math.floor(abs / day), 'j'];
  return diff < 0 ? `il y a ${n} ${unit}` : `dans ${n} ${unit}`;
}

const EUR = new Intl.NumberFormat('fr-FR', { style: 'currency', currency: 'EUR' });
const EUR4 = new Intl.NumberFormat('fr-FR', {
  style: 'currency',
  currency: 'EUR',
  minimumFractionDigits: 4,
  maximumFractionDigits: 4,
});

export type Tax = 'HT' | 'TTC' | null;

function withTax(text: string, tax: Tax): string {
  return tax ? `${text} ${tax}` : text;
}

/** Centimes → « 49,00 € HT ». */
export function moneyCents(cents: number, tax: Tax = null): string {
  return withTax(EUR.format(cents / 100), tax);
}

/**
 * Micro-euros (crédits IA, coûts) → euros : 2 décimales, 4 en détail. Jamais de micro-euros bruts à l'écran.
 */
export function moneyMicros(micros: number, detail = false, tax: Tax = null): string {
  return withTax((detail ? EUR4 : EUR).format(micros / 1_000_000), tax);
}

const COMPACT = new Intl.NumberFormat('fr-FR', { maximumFractionDigits: 1 });
const INTEGER = new Intl.NumberFormat('fr-FR');

/** Tokens : « 340 », « 12,5 k », « 1,2 M » (nombre exact en info-bulle : integer). */
export function tokens(n: number): string {
  const abs = Math.abs(n);
  if (abs >= 1_000_000) return `${COMPACT.format(n / 1_000_000)} M`;
  if (abs >= 1_000) return `${COMPACT.format(n / 1_000)} k`;
  return INTEGER.format(n);
}

/** « 1 234 567 ». */
export function integer(n: number): string {
  return INTEGER.format(n);
}

/** Variation signée : « +12 % », « −3,5 % », « 0 % » (signe explicite, jamais la couleur seule). */
export function signedPercent(delta: number): string {
  const text = COMPACT.format(Math.abs(delta));
  if (delta > 0) return `+${text} %`;
  if (delta < 0) return `−${text} %`;
  return '0 %';
}
