import { Observable, defer, filter, map, switchMap, take, takeWhile, timer } from 'rxjs';

/** Un tour de polling : la dernière valeur, et pourquoi il s'arrête. */
export interface PollTick<T> {
  value: T;
  /** La condition est remplie (paiement confirmé…). */
  done: boolean;
  /** Le délai est écoulé sans que la condition soit remplie. */
  timedOut: boolean;
}

/**
 * Polling borné et visible (SPEC-00-socle.md §3.3) : interroge `source` toutes les `intervalMs` jusqu'à ce que
 * `isDone` soit vrai ou que `maxMs` soit écoulé ; émet chaque valeur, puis se termine. Un tour est sauté tant que
 * l'onglet est masqué. L'appelant se désabonne au démontage (takeUntilDestroyed).
 */
export function poll<T>(
  source: () => Observable<T>,
  isDone: (value: T) => boolean,
  { intervalMs = 2000, maxMs = 60_000 }: { intervalMs?: number; maxMs?: number } = {},
): Observable<PollTick<T>> {
  const started = Date.now();
  return timer(0, intervalMs).pipe(
    filter(() => typeof document === 'undefined' || document.visibilityState !== 'hidden'),
    switchMap(() => defer(source).pipe(take(1))),
    map((value) => {
      const done = isDone(value);
      return { value, done, timedOut: !done && Date.now() - started >= maxMs };
    }),
    takeWhile((tick) => !tick.done && !tick.timedOut, true),
  );
}
