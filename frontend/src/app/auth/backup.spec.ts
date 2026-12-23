import { describe, expect, it } from 'vitest';

import { deviceLine, liveDevices, quarantineText, requestText } from './backup';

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

describe('appareils', () => {
  const d = (id: string, used: string | null, revoked: string | null = null) => ({
    id,
    name: id,
    resources: ['https://api.e-actes.app/backup', 'https://ocr.e-actes.app'],
    createdAt: '2026-01-01T10:00:00Z',
    lastUsedAt: used,
    expiresAt: '2027-01-01T10:00:00Z',
    revokedAt: revoked,
  });

  it('garde les appareils reliés, le plus récent d’abord', () => {
    const list = liveDevices([
      d('a', '2026-03-01T10:00:00Z'),
      d('b', null, '2026-02-01T10:00:00Z'),
      d('c', '2026-05-01T10:00:00Z'),
    ]);
    expect(list.map((x) => x.id)).toEqual(['c', 'a']);
  });

  it('dit ce que fait l’appareil', () => {
    expect(deviceLine(d('a', null))).toMatch(/^sauvegarde chiffrée, OCR — relié le /);
  });
});
