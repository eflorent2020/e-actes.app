import { describe, expect, it } from 'vitest';

import { assistanceState, type AssistanceRequest } from './assistance.api';

const base: AssistanceRequest = {
  id: 'x',
  rustdeskId: '123456789',
  reason: 'r',
  createdAt: '2026-12-29T10:00:00Z',
  expiresAt: '2026-12-29T11:00:00Z',
  cancelledAt: null,
  startedAt: null,
  endedAt: null,
};
const at = (iso: string) => new Date(iso).getTime();

describe('assistanceState', () => {
  it('en attente, expirée, annulée, en cours, terminée', () => {
    expect(assistanceState(base, at('2026-12-29T10:30:00Z'))).toBe('En attente');
    expect(assistanceState(base, at('2026-12-29T11:00:00Z'))).toBe('Expirée');
    expect(
      assistanceState({ ...base, cancelledAt: base.createdAt }, at('2026-12-29T10:30:00Z')),
    ).toBe('Annulée');
    expect(
      assistanceState({ ...base, startedAt: base.createdAt }, at('2026-12-29T12:00:00Z')),
    ).toBe('En cours');
    expect(assistanceState({ ...base, startedAt: base.createdAt, endedAt: base.expiresAt })).toBe(
      'Terminée',
    );
  });
});
