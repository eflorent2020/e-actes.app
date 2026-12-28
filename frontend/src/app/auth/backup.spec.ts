import { describe, expect, it } from 'vitest';

import {
  bytes,
  deviceLine,
  deviceState,
  eventText,
  lastActivity,
  liveDevices,
  monthVolumes,
  percent,
  quarantineText,
  requestText,
  usagePath,
} from './backup';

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
    resources: ['https://api.alex-app.fr/backup', 'https://ocr.alex-app.fr'],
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
    expect(deviceLine(d('a', null))).toMatch(
      /^sauvegarde chiffrée, OCR — relié le .*, autorisé jusqu’au /,
    );
    expect(
      deviceLine({
        ...d('b', null),
        resources: ['https://mcp.alex-app.fr', 'https://api.alex-app.fr/llm'],
      }),
    ).toMatch(/^outils juridiques \(MCP\), assistant IA — /);
  });
});

describe('vue de la sauvegarde', () => {
  it('tailles et part du quota', () => {
    expect(bytes(512)).toBe('512 o');
    expect(bytes(1536)).toBe('1,5 Kio');
    expect(bytes(20 * 1024 ** 3)).toBe('20 Gio');
    expect(percent(80, 100)).toBe(80);
    expect(percent(150, 100)).toBe(100);
    expect(percent(5, 0)).toBe(0);
  });

  it('état d’un appareil : retard, resynchronisation, disque non chiffré', () => {
    const d = {
      grantId: 'g',
      name: 'P',
      os: null,
      diskEncryption: 'ON',
      lastPushAt: null,
      lastPullAt: '2026-12-01T10:00:00Z',
      headPrint: null,
      state: 'ok',
    } as const;
    expect(deviceState(d)).toEqual({ text: expect.stringMatching(/^reçu le /), alert: false });
    expect(deviceState({ ...d, state: 'late' }).alert).toBe(true);
    expect(deviceState({ ...d, state: 'resync' }).text).toContain('180 jours');
    expect(deviceState({ ...d, diskEncryption: 'OFF' })).toEqual({
      text: expect.stringContaining('NON chiffré'),
      alert: true,
    });
  });

  it('journal, courbe et volumes du mois', () => {
    expect(
      eventText({
        kind: 'MASS_DELETE',
        at: '2026-12-01T10:00:00Z',
        device: 'Portable',
        detail: '{"files": 120}',
      }),
    ).toMatch(/Suppression massive confirmée, 120 fichiers, Portable$/);
    const pts = [
      { day: '2026-11-30', storedBytes: 0, uploadedBytes: 5, downloadedBytes: 0 },
      { day: '2026-12-01', storedBytes: 50, uploadedBytes: 10, downloadedBytes: 3 },
      { day: '2026-12-02', storedBytes: 100, uploadedBytes: 20, downloadedBytes: 4 },
    ];
    expect(usagePath(pts, 100, 10)).toBe('M0.0,10.0 L50.0,5.0 L100.0,0.0');
    expect(usagePath(pts.slice(0, 1), 100, 10)).toBe('');
    expect(monthVolumes(pts, '2026-12-23')).toEqual({ up: 30, down: 7 });
  });
});

describe('fraîcheur de la sauvegarde', () => {
  const vault = { lastCommitAt: null, lastFileAt: null } as unknown as Parameters<
    typeof lastActivity
  >[0];
  const device = (lastPushAt: string | null, lastPullAt: string | null) =>
    ({ lastPushAt, lastPullAt }) as unknown as Parameters<typeof lastActivity>[1][number];

  it('dernière synchronisation : la plus récente des postes et du dernier envoi', () => {
    const v = {
      ...vault,
      lastCommitAt: '2026-12-20T10:00:00Z',
      lastFileAt: '2026-12-20T09:00:00Z',
    };
    expect(
      lastActivity(v, [device('2026-12-21T08:00:00Z', '2026-12-22T18:30:00Z'), device(null, null)]),
    ).toEqual({ label: 'Dernière synchronisation', at: '2026-12-22T18:30:00Z' });
    expect(lastActivity(v, [])).toEqual({
      label: 'Dernière synchronisation',
      at: '2026-12-20T10:00:00Z',
    });
  });

  it('sans synchronisation : la date du dernier fichier, sinon rien', () => {
    expect(
      lastActivity({ ...vault, lastFileAt: '2026-12-01T12:00:00Z' }, [device(null, null)]),
    ).toEqual({
      label: 'Dernier fichier',
      at: '2026-12-01T12:00:00Z',
    });
    expect(lastActivity(vault, [])).toBeNull();
  });
});
