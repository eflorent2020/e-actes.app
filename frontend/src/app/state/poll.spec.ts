import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { type PollTick, poll } from './poll';

describe('poll', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('s’arrête dès que la condition est remplie', () => {
    let n = 0;
    const ticks: PollTick<number>[] = [];
    let completed = false;
    poll(
      () => of(++n),
      (v) => v === 3,
      { intervalMs: 1000, maxMs: 60_000 },
    ).subscribe({
      next: (t) => ticks.push(t),
      complete: () => (completed = true),
    });
    vi.advanceTimersByTime(5000);
    expect(ticks.map((t) => t.value)).toEqual([1, 2, 3]);
    expect(ticks.at(-1)).toMatchObject({ done: true, timedOut: false });
    expect(completed).toBe(true);
  });

  it('s’arrête au délai, sans condition remplie', () => {
    const ticks: PollTick<string>[] = [];
    poll(
      () => of('PENDING'),
      (v) => v === 'PAID',
      { intervalMs: 1000, maxMs: 3000 },
    ).subscribe((t) => ticks.push(t));
    vi.advanceTimersByTime(10_000);
    expect(ticks.at(-1)).toMatchObject({ done: false, timedOut: true });
    expect(ticks).toHaveLength(4); // 0, 1, 2, 3 s
  });

  it('désabonné (démontage) : plus aucun appel', () => {
    const source = vi.fn(() => of(0));
    const sub = poll(source, () => false, { intervalMs: 1000 }).subscribe();
    vi.advanceTimersByTime(1500);
    sub.unsubscribe();
    vi.advanceTimersByTime(10_000);
    expect(source).toHaveBeenCalledTimes(2);
  });
});
