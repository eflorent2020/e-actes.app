import { describe, expect, it } from 'vitest';

import { keyFailure } from './llm-key.api';

describe('keyFailure (réponses du routeur, format OpenAI)', () => {
  it('401 ou invalid_api_key : clé refusée', () => {
    expect(keyFailure(401, { error: { code: 'invalid_api_key' } }).reason).toBe('invalid');
    expect(keyFailure(400, { error: { code: 'invalid_api_key' } }).reason).toBe('invalid');
  });

  it('403 : clé valide, accès IA terminé', () => {
    expect(keyFailure(403, { error: { code: 'access_required' } }).reason).toBe('no-access');
  });

  it('503 : routeur fermé ; autre : générique', () => {
    expect(keyFailure(503, null).reason).toBe('closed');
    expect(keyFailure(500, 'html').reason).toBe('other');
  });
});
