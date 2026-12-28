import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

import { statusLook } from './status';

/** Les valeurs des énumérations `status` du contrat (openapi.yaml), relues pour ne pas en oublier. */
const yaml = readFileSync(
  resolve(process.cwd(), '../backend/src/main/resources/static/openapi.yaml'),
  'utf8',
);
const contractStatuses = [
  ...yaml.matchAll(/(?:status|einvoiceStatus): \{ type: string, enum: \[([^\]]+)\] \}/g),
].flatMap((m) => m[1].split(',').map((s) => s.trim()));

describe('statusLook', () => {
  it('chaque statut du contrat a un libellé français', () => {
    expect(contractStatuses.length).toBeGreaterThan(10);
    for (const status of contractStatuses) {
      expect(statusLook(status).label, status).not.toBe(status);
    }
  });

  it('statut inconnu : affiché tel quel, en neutre', () => {
    expect(statusLook('NOUVEAU')).toEqual({ label: 'NOUVEAU', tone: 'neutral', icon: 'info' });
  });
});
