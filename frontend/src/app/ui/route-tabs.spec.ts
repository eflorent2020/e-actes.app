import { describe, expect, it } from 'vitest';

import { type RouteTab, activeTabIndex, tabIndexAfter } from './route-tabs';

const TABS: RouteTab[] = [
  { path: '/compte', label: 'Vue d’ensemble', icon: 'layers', exact: true },
  { path: '/compte/profil', label: 'Profil', icon: 'file' },
  { path: '/compte/appareils', label: 'Appareils', icon: 'laptop' },
];

describe('activeTabIndex (regex sur l’URL → tests requis)', () => {
  it('chemin exact, requête et fragment ignorés', () => {
    expect(activeTabIndex(TABS, '/compte')).toBe(0);
    expect(activeTabIndex(TABS, '/compte?x=1')).toBe(0);
    expect(activeTabIndex(TABS, '/compte/profil?retour=/tarifs#siren')).toBe(1);
  });

  it('sous-page : l’onglet parent reste actif, mais pas un onglet « exact »', () => {
    expect(activeTabIndex(TABS, '/compte/appareils/abc')).toBe(2);
    expect(activeTabIndex(TABS, '/compte/inconnu')).toBe(-1);
  });

  it('un préfixe de mot ne suffit pas', () => {
    expect(activeTabIndex(TABS, '/compte/profilage')).toBe(-1);
  });
});

describe('tabIndexAfter', () => {
  it('flèches en boucle, Début, Fin ; autre touche : rien', () => {
    expect(tabIndexAfter(0, 3, 'ArrowRight')).toBe(1);
    expect(tabIndexAfter(2, 3, 'ArrowRight')).toBe(0);
    expect(tabIndexAfter(0, 3, 'ArrowLeft')).toBe(2);
    expect(tabIndexAfter(1, 3, 'Home')).toBe(0);
    expect(tabIndexAfter(1, 3, 'End')).toBe(2);
    expect(tabIndexAfter(1, 3, 'Enter')).toBeNull();
  });
});
