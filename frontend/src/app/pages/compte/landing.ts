import { ROUTES } from '../../routes';
import { ACCOUNT_TABS } from './tabs';

/**
 * L'onglet ouvert en arrivant dans le compte (depuis la connexion, un lien, l'adresse tapée) : le profil tant que
 * l'identité de facturation manque, puis l'abonnement tant qu'il n'y en a pas, sinon la vue d'ensemble. (pure,
 * testée)
 */
export function landingTab(hasBillingProfile: boolean, subscribed: boolean): string {
  if (!hasBillingProfile) return ROUTES.compteProfil;
  if (!subscribed) return ROUTES.compteAbonnement;
  return ROUTES.compte;
}

/**
 * `from` est-il une rubrique du compte ? Cliquer l'onglet « Vue d'ensemble » depuis une autre rubrique l'ouvre
 * vraiment ; la connexion (/compte/connexion…) n'en est pas une. (pure, testée)
 */
export function withinAccount(from: string | null | undefined): boolean {
  if (!from) return false;
  const path = from.split(/[?#]/)[0];
  return (
    [...ACCOUNT_TABS.map((t) => t.path), ROUTES.compteAchats].some(
      (p) => p !== ROUTES.compte && (path === p || path.startsWith(p + '/')),
    ) || path === ROUTES.compte
  );
}
