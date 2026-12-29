import { describe, expect, it } from 'vitest';

import { accountTabs } from './tabs';

describe('accountTabs', () => {
  it('pastilles courtes : icône d’attention, J-n, nombre ; le texte complet reste lu', () => {
    const tabs = accountTabs({
      profile: 'à compléter',
      subscription: 'Essai · J-12',
      invoices: '2 nouveaux',
      backup: null,
      assistant: null,
    });
    const by = (label: string) => tabs.find((t) => t.label === label)!;
    expect(tabs.map((t) => t.label).slice(0, 3)).toEqual([
      'Profil',
      'Abonnement',
      'Vue d’ensemble',
    ]);
    expect(by('Profil')).toMatchObject({ alert: true, badgeLabel: 'à compléter' });
    expect(by('Abonnement')).toMatchObject({ badge: 'J-12', badgeLabel: 'Essai · J-12' });
    expect(by('Factures')).toMatchObject({ badge: '2', badgeLabel: '2 nouveaux' });
    expect(by('Sauvegardes').alert).toBe(false);
  });
  it('un impayé est une alerte', () => {
    const tabs = accountTabs({
      profile: null,
      subscription: 'Impayé',
      invoices: null,
      backup: null,
      assistant: null,
    });
    expect(tabs.find((t) => t.label === 'Abonnement')).toMatchObject({
      alert: true,
      badgeLabel: 'Impayé',
    });
  });
});
