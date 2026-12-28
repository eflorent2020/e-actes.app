/**
 * Assistant IA du compte (SPEC-10-espace-client.md §4) : séries de la consommation, journal paginé, textes.
 * Fonctions pures, testées (assistant.logic.spec.ts).
 */
import type { Entitlement, LlmRequestLine, LlmUsageHistory } from '../../../api/types';
import { dateShort } from '../../../ui/data/format';

export interface DailySeries {
  /** Jours (AAAA-MM-JJ, Paris), du plus ancien au plus récent. */
  days: string[];
  /** Modèles, du plus dépensier au moins dépensier. */
  models: string[];
  /** values[m][d] : micro-euros dépensés par le modèle m le jour d. */
  values: number[][];
}

/** La dépense par jour et par modèle de la période en cours (jours sans dépense : 0). */
export function dailySeries(rows: LlmUsageHistory['by_day'] | null | undefined): DailySeries {
  const list = rows ?? [];
  const days = [...new Set(list.map((r) => r.day ?? ''))].filter(Boolean).sort();
  const spend = new Map<string, number>();
  for (const r of list)
    spend.set(r.model ?? '', (spend.get(r.model ?? '') ?? 0) + (r.spent_micro_eur ?? 0));
  const models = [...spend.keys()].sort((a, b) => (spend.get(b) ?? 0) - (spend.get(a) ?? 0));
  const values = models.map((m) =>
    days.map((d) =>
      list
        .filter((r) => r.model === m && r.day === d)
        .reduce((s, r) => s + (r.spent_micro_eur ?? 0), 0),
    ),
  );
  return { days, models, values };
}

/** La période en cours, en clair : « du 1 déc. 2026 au 31 déc. 2026 ». */
export function periodText(usage: LlmUsageHistory | null): string {
  const p = usage?.periods?.[0];
  if (!p?.period_start || !p.period_end) return '';
  return `du ${dateShort(p.period_start)} au ${dateShort(p.period_end)}`;
}

/** Ajoute une page du journal sans doublon (le curseur `before` est une date : deux lignes peuvent la partager). */
export function appendRequests(
  shown: readonly LlmRequestLine[],
  page: readonly LlmRequestLine[],
): LlmRequestLine[] {
  const seen = new Set(shown.map((r) => r.id));
  return [...shown, ...page.filter((r) => !seen.has(r.id))];
}

/** Le curseur de la page suivante : la date de la dernière ligne, ou null s'il n'y a plus rien à charger. */
export function nextBefore(page: readonly LlmRequestLine[], limit: number): string | null {
  return page.length >= limit ? (page[page.length - 1]?.created_at ?? null) : null;
}

/** L'accès IA vient de se terminer (droit LLM_ROUTER clos), sans offre IA aujourd'hui. */
export function aiAccessEnded(
  entitlements: readonly Entitlement[] | null,
  hasAi: boolean,
): boolean {
  return !hasAi && (entitlements ?? []).some((e) => e.role === 'LLM_ROUTER' && !!e.endedAt);
}

/** Les tokens d'une requête : « 1 200 → 340 (cache 800, raisonnement 120) ». */
export function tokensText(r: LlmRequestLine, fmt: (n: number) => string): string {
  const extra = [
    r.cached_input_tokens ? `cache ${fmt(r.cached_input_tokens)}` : null,
    r.reasoning_tokens ? `raisonnement ${fmt(r.reasoning_tokens)}` : null,
  ].filter(Boolean);
  const base = `${fmt(r.input_tokens ?? 0)} → ${fmt(r.output_tokens ?? 0)}`;
  return extra.length ? `${base} (${extra.join(', ')})` : base;
}
