/**
 * La géométrie des graphiques SVG maison (SPEC-00-socle.md §5.1 : sparklines, jauges, barres — aucune
 * dépendance). Fonctions pures, testées (geometry.spec.ts).
 */

/** Le tracé d'une sparkline dans un cadre w × h (marge de 1 px pour le trait) ; vide sous deux points. */
export function sparklinePath(values: readonly number[], w: number, h: number): string {
  if (values.length < 2) return '';
  const min = Math.min(...values);
  const max = Math.max(...values);
  const span = max - min || 1;
  const step = (w - 2) / (values.length - 1);
  return values
    .map((v, i) => {
      const x = 1 + i * step;
      const y = max === min ? h / 2 : 1 + (h - 2) * (1 - (v - min) / span);
      return `${i === 0 ? 'M' : 'L'}${x.toFixed(1)} ${y.toFixed(1)}`;
    })
    .join('');
}

/** Niveau d'une jauge : seuils de 80 % et 100 % (SPEC-10 : alertes de budget). */
export type GaugeLevel = 'ok' | 'warn' | 'over';

export interface GaugeModel {
  /** Part de l'inclus consommée (0–100) et part du portefeuille consommée au-delà (0–100), sur la même barre. */
  includedPct: number;
  walletPct: number;
  level: GaugeLevel;
  /** Pourcentage de l'inclus consommé, non borné (« 112 % »). */
  usedPct: number;
}

/**
 * Jauge de budget empilée : l'inclus de l'offre, puis le portefeuille (crédits) une fois l'inclus épuisé. La barre
 * représente inclus + portefeuille disponible ; le niveau se lit sur l'inclus seul.
 */
export function gaugeModel(used: number, included: number, wallet = 0): GaugeModel {
  const capacity = Math.max(included + wallet, 1);
  const fromIncluded = Math.min(Math.max(used, 0), included);
  const fromWallet = Math.min(Math.max(used - included, 0), wallet);
  const usedPct = included > 0 ? (used / included) * 100 : used > 0 ? 100 : 0;
  return {
    includedPct: (fromIncluded / capacity) * 100,
    walletPct: (fromWallet / capacity) * 100,
    level: usedPct >= 100 ? 'over' : usedPct >= 80 ? 'warn' : 'ok',
    usedPct,
  };
}

/** Un maximum « rond » pour un axe : 1, 2 ou 5 × 10ⁿ au-dessus de la valeur. */
export function niceMax(value: number): number {
  if (value <= 0) return 1;
  const power = 10 ** Math.floor(Math.log10(value));
  const unit = [1, 2, 5, 10].find((m) => m * power >= value) ?? 10;
  return unit * power;
}

export interface Bar {
  x: number;
  y: number;
  w: number;
  h: number;
}

/** Les barres verticales d'un graphique de hauteur h et largeur w, sous un maximum commun. */
export function barLayout(
  values: readonly number[],
  w: number,
  h: number,
  max = niceMax(Math.max(0, ...values)),
): Bar[] {
  const n = values.length || 1;
  const slot = w / n;
  const bw = Math.max(2, slot * 0.7);
  return values.map((v, i) => {
    const bh = (Math.max(v, 0) / max) * h;
    return { x: i * slot + (slot - bw) / 2, y: h - bh, w: bw, h: bh };
  });
}

/** Un segment de barre empilée : série `s`, colonne `i`. */
export interface StackRect extends Bar {
  s: number;
  i: number;
}

/**
 * Barres empilées : `values[s][i]` (série s, colonne i), chaque colonne cumulant ses séries de bas en haut sous un
 * maximum commun (le plus grand total, arrondi).
 */
export function stackedBars(
  values: readonly (readonly number[])[],
  w: number,
  h: number,
): StackRect[] {
  const n = values[0]?.length ?? 0;
  if (!n) return [];
  const totals = Array.from({ length: n }, (_, i) =>
    values.reduce((sum, row) => sum + Math.max(row[i] ?? 0, 0), 0),
  );
  const max = niceMax(Math.max(0, ...totals));
  const slot = w / n;
  const bw = Math.max(2, slot * 0.7);
  const out: StackRect[] = [];
  for (let i = 0; i < n; i++) {
    let y = h;
    values.forEach((row, s) => {
      const bh = (Math.max(row[i] ?? 0, 0) / max) * h;
      y -= bh;
      if (bh > 0) out.push({ s, i, x: i * slot + (slot - bw) / 2, y, w: bw, h: bh });
    });
  }
  return out;
}
