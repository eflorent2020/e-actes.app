/**
 * Ce que l'espace client dit de l'état du compte (SPEC-10-espace-client.md §1, §2.1) : offre actuelle, essai,
 * crédits IA, actions à faire, badges des onglets. Fonctions pures, testées (account-summary.logic.spec.ts).
 */
import type {
  Account,
  BillingInvoice,
  BillingSubscription,
  LlmUsageHistory,
  LlmWallet,
} from '../api/types';
import type { AccountBackup } from '../auth/api';
import { dateShort, moneyMicros } from '../ui/data/format';

const DAY_MS = 86_400_000;
const LIVE = ['TRIALING', 'ACTIVE', 'PAST_DUE'];

/** L'abonnement de base en cours (famille BASE, non résilié), le plus récent ; null sans abonnement. */
export function currentSubscription(
  subs: readonly BillingSubscription[] | null,
): BillingSubscription | null {
  const live = (subs ?? []).filter((s) => s.family === 'BASE' && LIVE.includes(s.status ?? ''));
  return (
    live.sort((a, b) =>
      (b.currentPeriodStart ?? '').localeCompare(a.currentPeriodStart ?? ''),
    )[0] ?? null
  );
}

/** Jours d'essai restants (arrondis au-dessus, 0 une fois l'essai fini), null hors essai. */
export function trialDaysLeft(sub: BillingSubscription | null, now: number): number | null {
  if (sub?.status !== 'TRIALING' || !sub.trialEnd) return null;
  return Math.max(0, Math.ceil((Date.parse(sub.trialEnd) - now) / DAY_MS));
}

/** La puce d'offre de l'en-tête du compte. */
export function offerChip(sub: BillingSubscription | null): {
  text: string;
  tone: 'ok' | 'info' | 'danger' | 'neutral';
} {
  if (!sub) return { text: 'Sans abonnement', tone: 'neutral' };
  if (sub.status === 'TRIALING' && sub.trialEnd) {
    return { text: `${sub.product} · essai jusqu’au ${dateShort(sub.trialEnd)}`, tone: 'info' };
  }
  if (sub.status === 'PAST_DUE')
    return { text: `${sub.product} · paiement en retard`, tone: 'danger' };
  return { text: sub.product ?? 'Abonnement', tone: 'ok' };
}

export type CreditsLevel = 'ok' | 'low' | 'empty' | 'none';

export interface CreditsState {
  level: CreditsLevel;
  /** Inclus restants de la période, en micro-euros. */
  includedLeft: number;
  /** Crédits achetés utilisables, en micro-euros. */
  walletLeft: number;
  /** Fin de la période en cours. */
  periodEnd: string | null;
}

/**
 * Crédits IA restants : l'inclus de la période en cours, puis le portefeuille. `low` sous 10 % de ce dont la
 * période disposait (inclus + portefeuille), `empty` à zéro, `none` sans offre IA.
 */
export function creditsState(
  usage: LlmUsageHistory | null,
  wallet: LlmWallet | null,
): CreditsState {
  const period = usage?.periods?.[0];
  const allowance = period?.allowance_micro_eur ?? 0;
  const includedLeft = Math.max(0, allowance - (period?.allowance_spent_micro_eur ?? 0));
  const walletLeft = Math.max(0, wallet?.spendable_micro_eur ?? 0);
  const periodEnd = period?.period_end ?? null;
  if (!period && !walletLeft) return { level: 'none', includedLeft: 0, walletLeft: 0, periodEnd };
  const left = includedLeft + walletLeft;
  const capacity = allowance + walletLeft;
  const level: CreditsLevel =
    left <= 0 ? 'empty' : capacity > 0 && left / capacity < 0.1 ? 'low' : 'ok';
  return { level, includedLeft, walletLeft, periodEnd };
}

export interface AccountAction {
  id: 'payment' | 'past-due' | 'backup' | 'profile' | 'email' | 'credits';
  severity: 'danger' | 'warn' | 'info';
  text: string;
  link: string;
  label: string;
}

export interface SummaryInput {
  account: Account | null;
  subscription: BillingSubscription | null;
  backup: AccountBackup | null;
  credits: CreditsState;
}

/** Les actions à faire, par ordre de gravité (§2.1) ; vide quand tout va bien. */
export function accountActions(i: SummaryInput): AccountAction[] {
  const out: AccountAction[] = [];
  const sub = i.subscription;
  if (sub?.paymentProcessing) {
    out.push({
      id: 'payment',
      severity: 'info',
      text: 'Un prélèvement est en cours de confirmation par votre banque.',
      link: '/compte/abonnement',
      label: 'Voir mon abonnement',
    });
  }
  if (sub?.status === 'PAST_DUE') {
    const until = sub.graceUntil ? ` jusqu’au ${dateShort(sub.graceUntil)}` : '';
    out.push({
      id: 'past-due',
      severity: 'danger',
      text: `Échéance impayée : votre accès est maintenu${until}.`,
      link: '/compte/abonnement',
      label: 'Mettre à jour ma carte',
    });
  }
  if (i.backup?.confirmations?.length) {
    out.push({
      id: 'backup',
      severity: 'warn',
      text: 'Une opération sur votre sauvegarde attend votre confirmation.',
      link: '/compte/sauvegardes',
      label: 'Confirmer ou refuser',
    });
  }
  if (i.account && !i.account.billing) {
    out.push({
      id: 'profile',
      severity: 'warn',
      text: 'Votre identité de facturation manque : elle est exigée avant tout achat.',
      link: '/compte/profil',
      label: 'Compléter mon profil',
    });
  }
  if (i.account && !i.account.emailVerified) {
    out.push({
      id: 'email',
      severity: 'warn',
      text: 'Votre adresse email n’est pas encore confirmée.',
      link: '/compte/connexion',
      label: 'Renvoyer l’email',
    });
  }
  if (i.credits.level === 'empty' || i.credits.level === 'low') {
    out.push({
      id: 'credits',
      severity: i.credits.level === 'empty' ? 'danger' : 'warn',
      text:
        i.credits.level === 'empty'
          ? 'Vos crédits IA sont épuisés : l’assistant ne répond plus avec l’offre alex-app.fr.'
          : 'Il vous reste moins de 10 % de vos crédits IA.',
      link: '/compte/assistant-ia#credits',
      label: 'Voir mes crédits',
    });
  }
  const rank = { danger: 0, warn: 1, info: 2 };
  return out.sort((a, b) => rank[a.severity] - rank[b.severity]);
}

/** Documents émis après la dernière visite de l'onglet Factures (mémoire locale du navigateur). */
export function newDocuments(
  invoices: readonly BillingInvoice[] | null,
  lastSeen: string | null,
): number {
  if (!invoices || !lastSeen) return 0;
  return invoices.filter((i) => (i.issuedAt ?? '') > lastSeen).length;
}

export interface TabBadges {
  assistant: string | null;
  subscription: string | null;
  invoices: string | null;
  backup: string | null;
  profile: string | null;
}

/** Les badges des onglets (§1) : texte court, lu par les lecteurs d'écran. */
export function tabBadges(i: SummaryInput & { newInvoices: number; now: number }): TabBadges {
  const days = trialDaysLeft(i.subscription, i.now);
  return {
    assistant:
      i.credits.level === 'empty' ? 'épuisés' : i.credits.level === 'low' ? '< 10 %' : null,
    subscription:
      i.subscription?.status === 'PAST_DUE' ? 'Impayé' : days !== null ? `Essai · J-${days}` : null,
    invoices: i.newInvoices > 0 ? `${i.newInvoices} nouveau${i.newInvoices > 1 ? 'x' : ''}` : null,
    backup: i.backup?.confirmations?.length ? 'à confirmer' : null,
    profile: i.account && !i.account.billing ? 'à compléter' : null,
  };
}

/**
 * La phrase de synthèse des crédits (§2.1, §4.2) : « 12,40 € restants : 7,60 € inclus jusqu'au 31 janv. 2027 puis
 * 4,80 € de crédits achetés. »
 */
export function creditsSentence(c: CreditsState): string {
  if (c.level === 'none') return 'Aucun crédit IA sur ce compte.';
  const total = moneyMicros(c.includedLeft + c.walletLeft);
  if (c.level === 'empty') return 'Crédits épuisés.';
  const until = c.periodEnd ? ` jusqu’au ${dateShort(c.periodEnd)}` : '';
  if (c.includedLeft > 0 && c.walletLeft > 0) {
    return `${total} restants : ${moneyMicros(c.includedLeft)} inclus${until} puis ${moneyMicros(c.walletLeft)} de crédits achetés.`;
  }
  if (c.includedLeft > 0) return `${total} restants, inclus dans votre offre${until}.`;
  return `${total} de crédits achetés restants.`;
}
