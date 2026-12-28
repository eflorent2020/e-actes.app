/**
 * La barre de filtres des écrans de données (SPEC-00-socle.md §5, `ea-filter-bar`) : période, statut, recherche,
 * reflétés dans l'URL (adresse partageable). Fonctions pures, testées (filters.spec.ts).
 */

export const PERIODS = [
  { id: '7j', label: '7 jours' },
  { id: '30j', label: '30 jours' },
  { id: 'mois', label: 'Mois en cours' },
  { id: 'mois-precedent', label: 'Mois précédent' },
  { id: '12m', label: '12 mois' },
  { id: 'perso', label: 'Personnalisée' },
] as const;

export type PeriodId = (typeof PERIODS)[number]['id'];

export interface Filters {
  period: PeriodId;
  /** Bornes incluses, AAAA-MM-JJ (jour de Paris). */
  from: string;
  to: string;
  status: string | null;
  q: string;
}

const ISO_DAY = /^\d{4}-\d{2}-\d{2}$/;
const DEFAULT_PERIOD: PeriodId = '30j';

/** Le jour calendaire de Paris d'un instant : « 2026-12-28 ». */
export function parisDay(now: Date): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Paris' }).format(now);
}

function shift(day: string, days: number): string {
  const d = new Date(`${day}T12:00:00Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}

function monthStart(day: string, monthsBack: number): string {
  const d = new Date(`${day.slice(0, 7)}-01T12:00:00Z`);
  d.setUTCMonth(d.getUTCMonth() - monthsBack);
  return d.toISOString().slice(0, 10);
}

/** Les bornes d'une période prédéfinie, à la date du jour de Paris. */
export function periodRange(
  period: Exclude<PeriodId, 'perso'>,
  now: Date,
): { from: string; to: string } {
  const today = parisDay(now);
  switch (period) {
    case '7j':
      return { from: shift(today, -6), to: today };
    case 'mois':
      return { from: monthStart(today, 0), to: today };
    case 'mois-precedent':
      return { from: monthStart(today, 1), to: shift(monthStart(today, 0), -1) };
    case '12m':
      return { from: monthStart(today, 11), to: today };
    default:
      return { from: shift(today, -29), to: today };
  }
}

/** Les filtres d'une adresse (`?periode=…&du=…&au=…&statut=…&q=…`), valeurs invalides ignorées. */
export function filtersFromQuery(query: Record<string, string | undefined>, now: Date): Filters {
  const asked = PERIODS.find((p) => p.id === query['periode'])?.id ?? DEFAULT_PERIOD;
  const from = query['du'];
  const to = query['au'];
  const custom =
    asked === 'perso' && from && to && ISO_DAY.test(from) && ISO_DAY.test(to) && from <= to;
  const period: PeriodId = asked === 'perso' && !custom ? DEFAULT_PERIOD : asked;
  const range = period === 'perso' ? { from: from!, to: to! } : periodRange(period, now);
  return {
    period,
    ...range,
    status: query['statut'] || null,
    q: (query['q'] ?? '').trim().slice(0, 200),
  };
}

/** L'adresse des filtres : les valeurs par défaut sont omises (adresse courte). */
export function filtersToQuery(f: Filters): Record<string, string | null> {
  return {
    periode: f.period === DEFAULT_PERIOD ? null : f.period,
    du: f.period === 'perso' ? f.from : null,
    au: f.period === 'perso' ? f.to : null,
    statut: f.status,
    q: f.q || null,
  };
}
