import { describe, expect, it } from 'vitest';

import { landingTab, withinAccount } from './landing';

describe('landingTab', () => {
  it('ouvre le profil tant que l’identité de facturation manque', () => {
    expect(landingTab(false, false)).toBe('/compte/profil');
    expect(landingTab(false, true)).toBe('/compte/profil');
  });
  it('puis l’abonnement tant qu’il n’y en a pas, sinon la vue d’ensemble', () => {
    expect(landingTab(true, false)).toBe('/compte/abonnement');
    expect(landingTab(true, true)).toBe('/compte');
  });
});

describe('withinAccount', () => {
  it('reconnaît les rubriques du compte', () => {
    expect(withinAccount('/compte/factures')).toBe(true);
    expect(withinAccount('/compte/profil?retour=/tarifs')).toBe(true);
    expect(withinAccount('/compte')).toBe(true);
  });
  it('pas la connexion, ni le reste du site, ni une arrivée directe', () => {
    expect(withinAccount('/compte/connexion?retour=/compte')).toBe(false);
    expect(withinAccount('/tarifs')).toBe(false);
    expect(withinAccount(null)).toBe(false);
  });
});
