import { ROUTES } from '../../routes';

/** Une entrée du menu de l'administration ; `ready: false` : écran à venir (lots F4 à F7), affiché désactivé. */
export interface AdminNavItem {
  label: string;
  icon: string;
  path?: string;
  ready: boolean;
}

export interface AdminNavGroup {
  label: string;
  items: AdminNavItem[];
}

/** Le menu de la console (SPEC-00-socle.md §2.3). */
export const ADMIN_NAV: readonly AdminNavGroup[] = [
  {
    label: 'Pilotage',
    items: [
      { label: 'Cockpit', icon: 'radar', path: ROUTES.admin, ready: true },
      { label: 'Finance', icon: 'landmark', ready: false },
      { label: 'Engagement', icon: 'target', ready: false },
    ],
  },
  {
    label: 'Comptes',
    items: [
      { label: 'Utilisateurs', icon: 'users', ready: false },
      { label: 'Journal', icon: 'book-open', ready: false },
      { label: 'Assistance', icon: 'lifebuoy', path: ROUTES.adminAssistance, ready: true },
    ],
  },
  {
    label: 'Assistant IA',
    items: [
      { label: 'Consommation', icon: 'cpu', ready: false },
      { label: 'Performances', icon: 'bolt', ready: false },
      { label: 'Routes', icon: 'git', ready: false },
      { label: 'Fournisseurs', icon: 'api', ready: false },
      { label: 'Offres IA', icon: 'spark', ready: false },
      { label: 'Crédits', icon: 'database', ready: false },
    ],
  },
  {
    label: 'Facturation',
    items: [
      { label: 'Catalogue', icon: 'tag', ready: false },
      { label: 'Abonnements', icon: 'calendar', ready: false },
      { label: 'Commandes', icon: 'inbox', ready: false },
      { label: 'Factures', icon: 'file', ready: false },
      { label: 'Paiements', icon: 'refresh', ready: false },
      { label: 'Vendeur', icon: 'briefcase', ready: false },
      { label: 'Facturation électronique', icon: 'seal', ready: false },
    ],
  },
  {
    label: 'Exploitation',
    items: [
      { label: 'Réglages', icon: 'sliders', ready: false },
      { label: 'Mon second facteur', icon: 'shield', path: ROUTES.adminSecurite, ready: true },
    ],
  },
];
