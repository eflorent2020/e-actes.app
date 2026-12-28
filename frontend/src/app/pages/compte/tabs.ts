import { ROUTES } from '../../routes';
import type { RouteTab } from '../../ui/route-tabs';

/**
 * Les rubriques de l'espace client, chacune à son adresse (SPEC-00-socle.md §2.1 : des routes, plus des
 * fragments).
 */
export const ACCOUNT_TABS: readonly RouteTab[] = [
  { path: ROUTES.compte, label: 'Vue d’ensemble', icon: 'layers', exact: true },
  { path: ROUTES.compteAbonnement, label: 'Abonnement', icon: 'calendar' },
  { path: ROUTES.compteFactures, label: 'Factures', icon: 'file' },
  { path: ROUTES.compteAssistantIa, label: 'Assistant IA', icon: 'spark' },
  { path: ROUTES.compteAppareils, label: 'Appareils', icon: 'laptop' },
  { path: ROUTES.compteSauvegardes, label: 'Sauvegardes', icon: 'cloud' },
  { path: ROUTES.compteProfil, label: 'Profil', icon: 'briefcase' },
  { path: ROUTES.compteSecurite, label: 'Sécurité', icon: 'lock' },
];
