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
];

/** Les onglets avec leurs pastilles d'état (badges du résumé du compte). */
export function accountTabs(badges: TabBadges | null): RouteTab[] {
  const byPath: Record<string, string | null | undefined> = {
    [ROUTES.compteAssistantIa]: badges?.assistant,
    [ROUTES.compteAbonnement]: badges?.subscription,
    [ROUTES.compteFactures]: badges?.invoices,
    [ROUTES.compteSauvegardes]: badges?.backup,
    [ROUTES.compteProfil]: badges?.profile,
  };
  return ACCOUNT_TABS.map((t) => ({ ...t, badge: byPath[t.path] ?? null }));
}
