import { describe, expect, it } from 'vitest';

import terms from '../../content/conditions-generales.md?raw';
import { TERMS_VERSION } from './site';

describe('conditions générales', () => {
  it('la version envoyée à l’achat est celle du texte publié', () => {
    expect(terms).toContain(`version: '${TERMS_VERSION}'`);
  });
});
