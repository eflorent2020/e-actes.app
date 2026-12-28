import { describe, expect, it } from 'vitest';

import { minutesLeft } from './stepup-banner';

describe('minutesLeft', () => {
  const now = Date.parse('2026-12-28T18:00:00Z');
  it('au plus proche, au moins 1 tant que valide, 0 une fois échu', () => {
    expect(minutesLeft('2026-12-28T18:05:00Z', now)).toBe(5);
    expect(minutesLeft('2026-12-28T18:05:02Z', now)).toBe(5); // horloge du serveur un peu en avance
    expect(minutesLeft('2026-12-28T18:04:01Z', now)).toBe(4);
    expect(minutesLeft('2026-12-28T18:00:10Z', now)).toBe(1);
    expect(minutesLeft('2026-12-28T17:59:59Z', now)).toBe(0);
    expect(minutesLeft(null, now)).toBe(0);
  });
});
