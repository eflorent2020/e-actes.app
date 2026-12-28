/**
 * Factures du compte (SPEC-10-espace-client.md §5.1) : années, filtres, totaux de l'année pour le comptable.
 * Fonctions pures, testées (invoices.logic.spec.ts).
 */
import type { BillingInvoice, BillingOrder } from '../../../api/types';

const parisYear = (iso: string) =>
  Number(
    new Intl.DateTimeFormat('en-CA', { year: 'numeric', timeZone: 'Europe/Paris' }).format(
      new Date(iso),
    ),
  );

export interface InvoiceFilters {
  year: number | null;
  kind: 'INVOICE' | 'CREDIT_NOTE' | null;
  q: string;
}

/** Les années présentes, la plus récente d'abord. */
export function invoiceYears(list: readonly BillingInvoice[]): number[] {
  return [...new Set(list.map((i) => parisYear(i.issuedAt ?? '1970-01-01')))].sort((a, b) => b - a);
}

/** Filtres de l'adresse (`?annee=2027&type=avoir&q=F2027`) ; l'année par défaut est la plus récente. */
export function filtersFromQuery(
  query: Record<string, string | undefined>,
  years: readonly number[],
): InvoiceFilters {
  const asked = Number(query['annee']);
  const year =
    query['annee'] === 'toutes' ? null : years.includes(asked) ? asked : (years[0] ?? null);
  const kind =
    query['type'] === 'avoir' ? 'CREDIT_NOTE' : query['type'] === 'facture' ? 'INVOICE' : null;
  return { year, kind, q: (query['q'] ?? '').trim().toUpperCase() };
}

export function filterInvoices(
  list: readonly BillingInvoice[],
  f: InvoiceFilters,
): BillingInvoice[] {
  return list.filter(
    (i) =>
      (f.year === null || parisYear(i.issuedAt ?? '1970-01-01') === f.year) &&
      (f.kind === null || i.kind === f.kind) &&
      (!f.q || (i.number ?? '').toUpperCase().includes(f.q)),
  );
}

export interface Totals {
  ht: number;
  vat: number;
  ttc: number;
}

/** Totaux (centimes) : les avoirs viennent en déduction, quel que soit le signe de leurs montants. */
export function totals(list: readonly BillingInvoice[]): Totals {
  return list.reduce<Totals>(
    (t, i) => {
      const sign = i.kind === 'CREDIT_NOTE' ? -1 : 1;
      return {
        ht: t.ht + sign * Math.abs(i.totalHtCents ?? 0),
        vat: t.vat + sign * Math.abs(i.totalVatCents ?? 0),
        ttc: t.ttc + sign * Math.abs(i.totalTtcCents ?? 0),
      };
    },
    { ht: 0, vat: 0, ttc: 0 },
  );
}

/** Une commande est terminée (plus rien à attendre du prestataire) ? */
export function orderSettled(o: BillingOrder): boolean {
  return !['CREATED', 'PENDING_PAYMENT'].includes(o.status ?? '');
}

/** Ce que dit l'écran de retour de paiement, selon l'état de la commande et le délai d'attente. */
export function orderReturnText(
  o: BillingOrder | null,
  timedOut: boolean,
): { kind: 'ok' | 'info' | 'error'; text: string } {
  if (o?.status === 'PAID') {
    return {
      kind: 'ok',
      text: `Paiement confirmé : ${o.product} est ajouté à votre compte, la facture est disponible.`,
    };
  }
  if (o?.status === 'FAILED' || o?.status === 'EXPIRED') {
    return {
      kind: 'error',
      text: 'Le paiement n’a pas abouti : rien n’a été prélevé. Vous pouvez recommencer.',
    };
  }
  if (timedOut) {
    return {
      kind: 'info',
      text: 'Paiement en cours de confirmation : nous vous écrivons dès qu’il est confirmé. Un prélèvement SEPA prend quelques jours ; vos crédits sont ajoutés à sa confirmation.',
    };
  }
  return { kind: 'info', text: 'Nous attendons la confirmation de votre banque…' };
}
