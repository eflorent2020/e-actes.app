import { ROUTES } from '../../routes';
import type { RouteTab } from '../../ui/route-tabs';

/**
 * Les rubriques de l'espace client, chacune à son adresse (SPEC-00-socle.md §2.1 : des routes, plus des
 * fragments). Fonctions pures, testées (tabs.spec.ts).
 */
export const ACCOUNT_TABS: readonly RouteTab[] = [
  { path: ROUTES.compte, label: 'Vue d’ensemble', icon: 'layers', exact: true },
  { path: ROUTES.compteProfil, label: 'Profil', icon: 'file' },
  { path: ROUTES.compteAppareils, label: 'Appareils', icon: 'laptop' },
  { path: ROUTES.compteSauvegardes, label: 'Sauvegardes', icon: 'cloud' },
];

/**
 * Les anciennes adresses à fragment (/compte#appareils : courriels d'alerte, plugin Obsidian) → la route qui
 * les remplace ; null si le fragment n'en est pas une.
 */
const LEGACY_FRAGMENTS: Record<string, string> = {
  facturation: ROUTES.compteProfil,
  appareils: ROUTES.compteAppareils,
  sauvegardes: ROUTES.compteSauvegardes,
};

export function legacyFragmentRoute(fragment: string | null | undefined): string | null {
  return fragment && Object.hasOwn(LEGACY_FRAGMENTS, fragment) ? LEGACY_FRAGMENTS[fragment] : null;
}
