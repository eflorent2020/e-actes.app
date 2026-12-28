import { describe, expect, it } from 'vitest';

import { stackSeries } from './time-chart';

describe('stackSeries', () => {
  it('cumule les séries, valeurs manquantes à zéro', () => {
    expect(
      stackSeries([
        { label: 'a', values: [1, 2, null] },
        { label: 'b', values: [10, null, 5] },
        { label: 'c', values: [100, 100, 100] },
      ]),
    ).toEqual([
      [1, 2, 0],
      [11, 2, 5],
      [111, 102, 105],
    ]);
  });
});
