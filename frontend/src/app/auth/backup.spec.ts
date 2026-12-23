import { describe, expect, it } from 'vitest';

import { quarantineText, requestText } from './backup';

describe('textes du bloc Sauvegarde', () => {
  it('dit ce que fera chaque demande', () => {
    const c = { id: 'x', status: 'PENDING', expiresAt: '2026-12-30T10:00:00Z' } as const;
    expect(requestText({ ...c, kind: 'DELETE' }).action).toBe('Supprimer la sauvegarde');
    expect(requestText({ ...c, kind: 'DELETE' }).detail).toContain('restent sur vos postes');
    expect(requestText({ ...c, kind: 'REPLACE' }).action).toBe('Remplacer la sauvegarde');
  });

  it('quarantaine : à décider, puis rétablissement attendu d’un poste', () => {
    const q = { n: 4, files: 12, since: null } as const;
    expect(quarantineText({ ...q, decision: 'PENDING' }).detail).toContain('12 fichiers');
    expect(quarantineText({ ...q, decision: 'PENDING' }).detail).toContain('rien n’a été effacé');
    expect(quarantineText({ ...q, files: 1, decision: 'RESTORE' }).detail).toContain(
      '1 fichier sera',
    );
  });
});
