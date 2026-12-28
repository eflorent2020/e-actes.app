import { describe, expect, it } from 'vitest';

import { barLayout, gaugeModel, niceMax, sparklinePath, stackedBars } from './geometry';

describe('sparklinePath', () => {
  it('du plus bas au plus haut, de gauche à droite', () => {
    expect(sparklinePath([0, 10], 102, 22)).toBe('M1.0 21.0L101.0 1.0');
  });

  it('série plate : au milieu ; moins de deux points : rien', () => {
    expect(sparklinePath([5, 5, 5], 52, 20)).toBe('M1.0 10.0L26.0 10.0L51.0 10.0');
    expect(sparklinePath([5], 50, 20)).toBe('');
  });
});

describe('gaugeModel', () => {
  it('sous 80 % de l’inclus : ok', () => {
    expect(gaugeModel(50, 100)).toEqual({
      includedPct: 50,
      walletPct: 0,
      level: 'ok',
      usedPct: 50,
    });
  });

  it('80 % : alerte ; 100 % : dépassé, le portefeuille prend le relais', () => {
    expect(gaugeModel(80, 100).level).toBe('warn');
    const m = gaugeModel(150, 100, 100);
    expect(m.level).toBe('over');
    expect(m.includedPct).toBe(50); // 100 sur une capacité de 200
    expect(m.walletPct).toBe(25);
    expect(m.usedPct).toBe(150);
  });

  it('portefeuille épuisé : la barre plafonne, le pourcentage dit la vérité', () => {
    const m = gaugeModel(500, 100, 100);
    expect(m.includedPct + m.walletPct).toBe(100);
    expect(m.usedPct).toBe(500);
  });

  it('sans inclus (portefeuille seul) ni consommation', () => {
    expect(gaugeModel(0, 0, 0)).toMatchObject({ includedPct: 0, walletPct: 0, level: 'ok' });
    expect(gaugeModel(10, 0, 40).walletPct).toBe(25);
  });
});

describe('axes et barres', () => {
  it('maximum rond', () => {
    expect(niceMax(0)).toBe(1);
    expect(niceMax(7)).toBe(10);
    expect(niceMax(130)).toBe(200);
    expect(niceMax(4100)).toBe(5000);
    expect(niceMax(0.03)).toBe(0.05);
  });

  it('barres sous le maximum, négatifs à zéro', () => {
    const bars = barLayout([5, 10, -1], 300, 100, 10);
    expect(bars[1]).toEqual({ x: 115, y: 0, w: 70, h: 100 });
    expect(bars[0].h).toBe(50);
    expect(bars[2].h).toBe(0);
  });
});

describe('stackedBars', () => {
  it('cumule les séries de bas en haut, sous le plus grand total arrondi', () => {
    const rects = stackedBars(
      [
        [5, 0],
        [5, 10],
      ],
      200,
      100,
    );
    // total max 10 → maximum 10 ; colonne 0 : 5 puis 5 empilés
    expect(rects.filter((r) => r.i === 0)).toEqual([
      { s: 0, i: 0, x: 15, y: 50, w: 70, h: 50 },
      { s: 1, i: 0, x: 15, y: 0, w: 70, h: 50 },
    ]);
    expect(rects.filter((r) => r.i === 1)).toHaveLength(1); // le zéro ne dessine rien
    expect(stackedBars([], 100, 100)).toEqual([]);
  });
});
