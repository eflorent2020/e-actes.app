import { ROUTES } from '../../routes';
import type { TabBadges } from '../../state/account-summary.logic';
import type { RouteTab } from '../../ui/route-tabs';

/**
 * Les rubriques de l'espace client, chacune à son adresse : le profil puis l'abonnement d'abord (ce qu'il faut
 * pour souscrire), puis la vue d'ensemble et le reste (SPEC-10-espace-client.md §1). L'onglet ouvert en arrivant :
 * landing.ts.
 */
export const ACCOUNT_TABS: readonly RouteTab[] = [
  { path: ROUTES.compteProfil, label: 'Profil', icon: 'briefcase' },
  { path: ROUTES.compteAbonnement, label: 'Abonnement', icon: 'calendar' },
  { path: ROUTES.compte, label: 'Vue d’ensemble', icon: 'layers', exact: true },
  { path: ROUTES.compteAssistantIa, label: 'Assistant IA', icon: 'spark' },
  { path: ROUTES.compteFactures, label: 'Factures', icon: 'file' },
  { path: ROUTES.compteAppareils, label: 'Appareils', icon: 'laptop' },
  { path: ROUTES.compteSauvegardes, label: 'Sauvegardes', icon: 'cloud' },
  { path: ROUTES.compteSecurite, label: 'Sécurité', icon: 'lock' },
  { path: ROUTES.compteAssistance, label: 'Aide', icon: 'lifebuoy' },
];

/**
 * Les onglets avec leurs pastilles d'état (badges du résumé du compte), courtes pour que les huit rubriques tiennent
 * sur une ligne : ce qui attend une action devient une icône d'attention (le texte reste lu et en infobulle), l'essai
 * « J-12 », les nouvelles factures leur nombre.
 */
export function accountTabs(badges: TabBadges | null): RouteTab[] {
  const trial = badges?.subscription?.match(/^Essai · (J-\d+)$/)?.[1] ?? null;
  const newInvoices = badges?.invoices?.match(/^(\d+) /)?.[1] ?? null;
  const byPath: Record<string, Pick<RouteTab, 'badge' | 'badgeLabel' | 'alert'>> = {
    [ROUTES.compteProfil]: { alert: !!badges?.profile, badgeLabel: badges?.profile },
    [ROUTES.compteSauvegardes]: { alert: !!badges?.backup, badgeLabel: badges?.backup },
    [ROUTES.compteAssistantIa]: {
      alert: !!badges?.assistant,
      badgeLabel: badges?.assistant && `crédits IA ${badges.assistant}`,
    },
    [ROUTES.compteAbonnement]: trial
      ? { badge: trial, badgeLabel: badges?.subscription }
      : { alert: !!badges?.subscription, badgeLabel: badges?.subscription },
    [ROUTES.compteFactures]: { badge: newInvoices, badgeLabel: badges?.invoices },
  };
  return ACCOUNT_TABS.map((t) => ({ ...t, ...byPath[t.path] }));
}
