/** La logique du tableau de données (`ea-data-table`). Fonctions pures, testées (table.spec.ts). */

export type SortDir = 'asc' | 'desc';

export interface Sort {
  key: string;
  dir: SortDir;
}

export type CellValue = string | number | null | undefined;

/** Clic sur un en-tête : même colonne → sens inverse ; autre colonne → croissant. */
export function nextSort(current: Sort | null, key: string): Sort {
  return current?.key === key
    ? { key, dir: current.dir === 'asc' ? 'desc' : 'asc' }
    : { key, dir: 'asc' };
}

const COLLATOR = new Intl.Collator('fr', { numeric: true, sensitivity: 'base' });

/** Compare deux cellules : nombres numériquement, textes à la française ; vides toujours à la fin. */
export function compareCells(a: CellValue, b: CellValue, dir: SortDir): number {
  const emptyA = a === null || a === undefined || a === '';
  const emptyB = b === null || b === undefined || b === '';
  if (emptyA || emptyB) return emptyA === emptyB ? 0 : emptyA ? 1 : -1;
  const order =
    typeof a === 'number' && typeof b === 'number' ? a - b : COLLATOR.compare(String(a), String(b));
  return dir === 'asc' ? order : -order;
}

/** Tri local (tableaux déjà entièrement chargés), stable. */
export function sortRows<T>(
  rows: readonly T[],
  sort: Sort | null,
  valueOf: (row: T, key: string) => CellValue,
): T[] {
  if (!sort) return [...rows];
  return rows
    .map((row, i) => ({ row, i }))
    .sort(
      (x, y) =>
        compareCells(valueOf(x.row, sort.key), valueOf(y.row, sort.key), sort.dir) || x.i - y.i,
    )
    .map((x) => x.row);
}

/** Nombre de pages (au moins 1). */
export function pageCount(total: number, size: number): number {
  return Math.max(1, Math.ceil(total / Math.max(1, size)));
}

/** « 21–40 sur 125 ». */
export function rangeText(page: number, size: number, total: number): string {
  if (total === 0) return '0 résultat';
  const first = page * size + 1;
  const last = Math.min(total, (page + 1) * size);
  return `${first}–${last} sur ${total}`;
}
