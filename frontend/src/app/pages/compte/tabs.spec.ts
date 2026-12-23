import { describe, expect, it } from 'vitest';

import { tabAfter, tabOf } from './tabs';

describe('onglets du compte', () => {
  it('lit l’onglet dans le fragment, Facturation sinon', () => {
    expect(tabOf('appareils')).toBe('appareils');
    expect(tabOf('sauvegardes')).toBe('sauvegardes');
    expect(tabOf(null)).toBe('facturation');
    expect(tabOf('inconnu')).toBe('facturation');
  });

  it('passe d’un onglet à l’autre au clavier, en boucle', () => {
    expect(tabAfter('facturation', 'ArrowRight')).toBe('appareils');
    expect(tabAfter('sauvegardes', 'ArrowRight')).toBe('facturation');
    expect(tabAfter('facturation', 'ArrowLeft')).toBe('sauvegardes');
    expect(tabAfter('appareils', 'Home')).toBe('facturation');
    expect(tabAfter('appareils', 'End')).toBe('sauvegardes');
    expect(tabAfter('appareils', 'Enter')).toBeNull();
  });
});
