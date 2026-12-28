import { describe, expect, it } from 'vitest';

import { compareCells, nextSort, pageCount, rangeText, sortRows } from './table';

describe('tri', () => {
  it('même colonne : inverse ; autre colonne : croissant', () => {
    expect(nextSort(null, 'a')).toEqual({ key: 'a', dir: 'asc' });
    expect(nextSort({ key: 'a', dir: 'asc' }, 'a')).toEqual({ key: 'a', dir: 'desc' });
    expect(nextSort({ key: 'a', dir: 'desc' }, 'b')).toEqual({ key: 'b', dir: 'asc' });
  });

  it('nombres numériquement, textes à la française, vides à la fin dans les deux sens', () => {
    expect(compareCells(2, 10, 'asc')).toBeLessThan(0);
    expect(compareCells('Étude', 'etude', 'asc')).toBe(0);
    expect(compareCells('dossier 2', 'dossier 10', 'asc')).toBeLessThan(0);
    expect(compareCells(null, 'a', 'asc')).toBe(1);
    expect(compareCells(null, 'a', 'desc')).toBe(1);
    expect(compareCells('', undefined, 'asc')).toBe(0);
  });

  it('tri stable, sans modifier l’original', () => {
    const rows = [
      { n: 'b', v: 1 },
      { n: 'a', v: 2 },
      { n: 'c', v: 1 },
    ];
    const sorted = sortRows(rows, { key: 'v', dir: 'asc' }, (r, k) => r[k as 'v']);
    expect(sorted.map((r) => r.n)).toEqual(['b', 'c', 'a']);
    expect(rows[0].n).toBe('b');
    expect(sortRows(rows, null, () => null)).toEqual(rows);
  });
});

describe('pagination', () => {
  it('pages et plage affichée', () => {
    expect(pageCount(0, 20)).toBe(1);
    expect(pageCount(125, 20)).toBe(7);
    expect(rangeText(1, 20, 125)).toBe('21–40 sur 125');
    expect(rangeText(6, 20, 125)).toBe('121–125 sur 125');
    expect(rangeText(0, 20, 0)).toBe('0 résultat');
  });
});
