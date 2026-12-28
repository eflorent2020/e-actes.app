import { describe, expect, it } from 'vitest';

import { legacyFragmentRoute } from './tabs';

describe('anciennes adresses à fragment du compte', () => {
  it('redirige chaque ancien onglet vers sa route', () => {
    expect(legacyFragmentRoute('appareils')).toBe('/compte/appareils');
    expect(legacyFragmentRoute('sauvegardes')).toBe('/compte/sauvegardes');
    expect(legacyFragmentRoute('facturation')).toBe('/compte/profil');
  });

  it('ignore tout autre fragment', () => {
    expect(legacyFragmentRoute(null)).toBeNull();
    expect(legacyFragmentRoute('')).toBeNull();
    expect(legacyFragmentRoute('contenu')).toBeNull();
    expect(legacyFragmentRoute('constructor')).toBeNull();
  });
});
