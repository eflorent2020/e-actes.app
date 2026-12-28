import { describe, expect, it } from 'vitest';

import type { LlmApiKey, LlmClientConfig, LlmWallet } from '../../../api/types';
import {
  activeKeys,
  copilotConfigText,
  eurosToMicros,
  lotSource,
  movementKind,
  nextExpiry,
  regenerateRequest,
} from './keys.logic';

const now = Date.parse('2027-01-10T00:00:00Z');
const key = (k: Partial<LlmApiKey>): LlmApiKey =>
  ({
    id: 'k',
    name: 'Copilot',
    kind: 'PERSONAL',
    createdAt: '2027-01-01T00:00:00Z',
    expiresAt: '2027-04-01T00:00:00Z',
    ...k,
  }) as LlmApiKey;

describe('clés', () => {
  it('actives : ni révoquées ni expirées, par type', () => {
    const keys = [
      key({ id: 'a' }),
      key({ id: 'b', revokedAt: '2027-01-05T00:00:00Z' }),
      key({ id: 'c', expiresAt: '2027-01-09T00:00:00Z' }),
      key({ id: 'd', kind: 'DEVICE' }),
    ];
    expect(activeKeys(keys, now).map((k) => k.id)).toEqual(['a', 'd']);
    expect(activeKeys(keys, now, 'PERSONAL').map((k) => k.id)).toEqual(['a']);
  });

  it('régénérer : mêmes réglages, durée la plus proche', () => {
    expect(
      regenerateRequest(key({ monthlyBudgetMicroEur: 5_000_000, allowedRoutes: ['m'] })),
    ).toEqual({
      name: 'Copilot',
      expiresInDays: 90,
      monthlyBudgetMicroEur: 5_000_000,
      allowedRoutes: ['m'],
    });
    expect(regenerateRequest(key({ expiresAt: '2027-01-31T00:00:00Z' })).expiresInDays).toBe(30);
    expect(regenerateRequest(key({ expiresAt: '2028-01-01T00:00:00Z' })).expiresInDays).toBe(365);
  });

  it('configuration Copilot, avec ou sans la clé', () => {
    const config = {
      baseUrl: 'https://api.alex-app.fr/llm/v1',
      defaultModel: 'auto',
    } as LlmClientConfig;
    expect(copilotConfigText(config, 'alx_x')).toContain('API key : alx_x');
    expect(copilotConfigText(config, null)).toContain('(votre clé alx_…)');
    expect(copilotConfigText(null, null)).toContain('Model name : auto');
  });
});

describe('crédits', () => {
  it('libellés des lots et mouvements', () => {
    expect(lotSource('PURCHASE')).toBe('Achat');
    expect(movementKind('CONSUME')).toBe('Consommation');
    expect(movementKind('NOUVEAU')).toBe('NOUVEAU');
  });

  it('prochaine expiration d’un lot non vide', () => {
    const wallet = {
      lots: [
        { remaining_micro_eur: 0, expires_at: '2027-02-01T00:00:00Z' },
        { remaining_micro_eur: 30_000_000, expires_at: '2027-11-12T00:00:00Z' },
        { remaining_micro_eur: 10_000_000, expires_at: '2027-06-01T00:00:00Z' },
      ],
    } as LlmWallet;
    expect(nextExpiry(wallet)).toEqual({ at: '2027-06-01T00:00:00Z', remaining: 10_000_000 });
    expect(nextExpiry(null)).toBeNull();
  });

  it('budget saisi en euros', () => {
    expect(eurosToMicros('12,50')).toBe(12_500_000);
    expect(eurosToMicros(' 5 ')).toBe(5_000_000);
    expect(eurosToMicros('')).toBeNull();
    expect(eurosToMicros('abc')).toBeNaN();
    expect(eurosToMicros('-1')).toBeNaN();
  });
});
