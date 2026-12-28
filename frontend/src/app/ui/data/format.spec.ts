import { describe, expect, it } from 'vitest';

import {
  dateRelative,
  dateShort,
  dateTime,
  integer,
  moneyCents,
  moneyMicros,
  signedPercent,
  tokens,
} from './format';

/** Intl met des espaces insécables (U+00A0, U+202F) : on compare sur des espaces simples. */
const plain = (s: string) => s.replace(/[  ]/g, ' ');

describe('dates (Europe/Paris)', () => {
  it('courte et détaillée', () => {
    expect(dateShort('2026-12-28T14:04:00Z')).toBe('28 déc. 2026');
    expect(dateTime('2026-12-28T14:04:00Z')).toBe('28/12/2026 à 15:04');
  });

  it('heure d’été et changement de jour au fuseau de Paris', () => {
    expect(dateTime('2026-07-01T22:30:00Z')).toBe('02/07/2026 à 00:30');
    expect(dateTime('2026-03-29T01:30:00Z')).toBe('29/03/2026 à 03:30'); // passage à l'heure d'été
  });

  it('relative sous 7 jours, date au-delà', () => {
    const now = Date.parse('2026-12-28T12:00:00Z');
    expect(dateRelative('2026-12-28T11:59:40Z', now)).toBe('à l’instant');
    expect(dateRelative('2026-12-28T11:15:00Z', now)).toBe('il y a 45 min');
    expect(dateRelative('2026-12-28T09:00:00Z', now)).toBe('il y a 3 h');
    expect(dateRelative('2026-12-25T12:00:00Z', now)).toBe('il y a 3 j');
    expect(dateRelative('2026-12-28T12:05:00Z', now)).toBe('dans 5 min');
    expect(dateRelative('2026-12-01T12:00:00Z', now)).toBe('1 déc. 2026');
  });
});

describe('montants', () => {
  it('centimes, HT / TTC explicites', () => {
    expect(plain(moneyCents(4900, 'HT'))).toBe('49,00 € HT');
    expect(plain(moneyCents(5880, 'TTC'))).toBe('58,80 € TTC');
    expect(plain(moneyCents(123456))).toBe('1 234,56 €');
    expect(plain(moneyCents(-500))).toBe('-5,00 €');
  });

  it('micro-euros : 2 décimales, 4 en détail', () => {
    expect(plain(moneyMicros(12_340_000))).toBe('12,34 €');
    expect(plain(moneyMicros(1_234))).toBe('0,00 €');
    expect(plain(moneyMicros(1_234, true))).toBe('0,0012 €');
  });
});

describe('nombres', () => {
  it('tokens compacts', () => {
    expect(tokens(340)).toBe('340');
    expect(plain(tokens(340_000))).toBe('340 k');
    expect(plain(tokens(12_500))).toBe('12,5 k');
    expect(plain(tokens(1_200_000))).toBe('1,2 M');
    expect(plain(integer(1_234_567))).toBe('1 234 567');
  });

  it('variation signée', () => {
    expect(signedPercent(12)).toBe('+12 %');
    expect(signedPercent(-3.54)).toBe('−3,5 %');
    expect(signedPercent(0)).toBe('0 %');
  });
});
