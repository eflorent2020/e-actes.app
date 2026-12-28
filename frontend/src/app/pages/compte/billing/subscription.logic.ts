/**
 * Abonnement (SPEC-10-espace-client.md §3) : ce qu'un changement d'offre fera, dit avant de confirmer (§3.3), et
 * les offres proposées. Fonctions pures, testées (subscription.logic.spec.ts).
 */
import type { AccountProduct, BillingSubscription, PublicPrice } from '../../../api/types';
import { dateShort, moneyCents } from '../../../ui/data/format';

export type ChangeKind = 'up' | 'down' | 'trial';

export interface ChangeEffect {
  kind: ChangeKind;
  /** L'effet, en une ou deux phrases, avant confirmation. */
  text: string;
  /** Le bouton dit l'effet, jamais « OK ». */
  button: string;
}

/** Le premier prix mensuel (ou le premier prix) d'un produit. */
export function mainPrice(p: AccountProduct | null | undefined): PublicPrice | null {
  const prices = p?.product?.prices ?? [];
  return prices.find((x) => x.billingInterval === 'MONTH') ?? prices[0] ?? null;
}

/**
 * Estimation **indicative** de la différence au prorata jusqu'à la fin de la période (TTC, centimes) : le montant
 * exact est calculé par le prestataire de paiement.
 */
export function prorataEstimate(
  sub: BillingSubscription,
  target: PublicPrice,
  now: number,
): number {
  const start = Date.parse(sub.currentPeriodStart ?? '');
  const end = Date.parse(sub.currentPeriodEnd ?? '');
  if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) return 0;
  const left = Math.min(1, Math.max(0, (end - now) / (end - start)));
  const diff = (target.amountTtcCents ?? 0) - (sub.amountTtcCents ?? 0);
  return Math.max(0, Math.round(diff * left));
}

/** Ce que fera le passage de l'abonnement `sub` au produit `target` (§3.3). */
export function changeEffect(
  sub: BillingSubscription,
  target: AccountProduct,
  now: number,
): ChangeEffect {
  const price = mainPrice(target);
  const name = target.product?.displayName ?? 'cette offre';
  const ttc = price ? moneyCents(price.amountTtcCents ?? 0, 'TTC') : '';
  if (sub.status === 'TRIALING' && sub.trialEnd) {
    return {
      kind: 'trial',
      text: `Immédiat, sans frais : votre essai continue jusqu’au ${dateShort(sub.trialEnd)}, avec ${name}.`,
      button: `Passer à ${name}`,
    };
  }
  const up = (target.product?.tier ?? 0) > (sub.tier ?? 0);
  const end = sub.currentPeriodEnd ? dateShort(sub.currentPeriodEnd) : 'la fin de la période';
  if (up) {
    const estimate = price ? moneyCents(prorataEstimate(sub, price, now), 'TTC') : '';
    return {
      kind: 'up',
      text:
        `Immédiat. Vous payez aujourd’hui la différence au prorata jusqu’au ${end} (environ ${estimate}, ` +
        `montant indicatif calculé par le prestataire de paiement), puis ${ttc} par mois. ` +
        'Les nouveaux services sont activés dès la confirmation du paiement.',
      button: `Passer à ${name} maintenant`,
    };
  }
  return {
    kind: 'down',
    text:
      `À la fin de la période payée, le ${end}. Vous gardez l’offre actuelle jusque-là. Vos crédits IA achetés ` +
      'restent sur votre compte jusqu’à leur expiration et redeviennent utilisables si vous reprenez l’offre IA ; ' +
      'd’ici là, l’assistant fonctionne avec votre propre clé.',
    button: `Programmer le passage à ${name}`,
  };
}

/** Les offres de base proposées, par niveau. */
export function baseOffers(products: readonly AccountProduct[] | null): AccountProduct[] {
  return (products ?? [])
    .filter((p) => p.product?.family === 'BASE' && p.product?.kind === 'SUBSCRIPTION')
    .sort((a, b) => (a.product?.tier ?? 0) - (b.product?.tier ?? 0));
}

/** Les recharges de crédits IA (famille LLM_CREDITS). */
export function creditOffers(products: readonly AccountProduct[] | null): AccountProduct[] {
  return (products ?? []).filter((p) => p.product?.family === 'LLM_CREDITS');
}

/** Pourquoi une offre n'est pas proposée au compte (champ `reason` de l'API). */
export function ineligibleText(reason: string | null | undefined): string {
  return reason === 'ROLE_REQUIRED'
    ? 'Réservé à l’offre avec IA.'
    : 'Cette offre n’est pas disponible pour votre compte.';
}

/** La souscription est confirmée par le serveur (essai ou payée). */
export function subscriptionLive(subs: readonly BillingSubscription[], id: string): boolean {
  return subs.some((s) => s.id === id && (s.status === 'TRIALING' || s.status === 'ACTIVE'));
}
