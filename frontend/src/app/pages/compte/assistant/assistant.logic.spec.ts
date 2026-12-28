import { describe, expect, it } from 'vitest';

import type { Entitlement, LlmRequestLine, LlmUsageHistory } from '../../../api/types';
import {
  aiAccessEnded,
  appendRequests,
  dailySeries,
  nextBefore,
  periodText,
  tokensText,
} from './assistant.logic';

describe('dailySeries', () => {
  it('jours triés, modèles du plus dépensier, zéros comblés', () => {
    const s = dailySeries([
      { day: '2026-12-02', model: 'b', spent_micro_eur: 100 },
      { day: '2026-12-01', model: 'a', spent_micro_eur: 50 },
      { day: '2026-12-02', model: 'a', spent_micro_eur: 20 },
      { day: '2026-12-03', model: 'b', spent_micro_eur: 300 },
    ] as LlmUsageHistory['by_day']);
    expect(s.days).toEqual(['2026-12-01', '2026-12-02', '2026-12-03']);
    expect(s.models).toEqual(['b', 'a']);
    expect(s.values).toEqual([
      [0, 100, 300],
      [50, 20, 0],
    ]);
    expect(dailySeries(null)).toEqual({ days: [], models: [], values: [] });
  });
});

describe('journal', () => {
  const line = (id: string, at: string) => ({ id, created_at: at }) as LlmRequestLine;
  it('ajout sans doublon, curseur de la page suivante', () => {
    const shown = [line('1', 't3'), line('2', 't2')];
    expect(appendRequests(shown, [line('2', 't2'), line('3', 't1')]).map((r) => r.id)).toEqual([
      '1',
      '2',
      '3',
    ]);
    expect(nextBefore([line('1', 't3'), line('2', 't2')], 2)).toBe('t2');
    expect(nextBefore([line('1', 't3')], 2)).toBeNull();
  });

  it('tokens d’une requête', () => {
    const f = (n: number) => String(n);
    expect(tokensText({ input_tokens: 10, output_tokens: 2 } as LlmRequestLine, f)).toBe('10 → 2');
    expect(
      tokensText(
        {
          input_tokens: 10,
          output_tokens: 2,
          cached_input_tokens: 8,
          reasoning_tokens: 1,
        } as LlmRequestLine,
        f,
      ),
    ).toBe('10 → 2 (cache 8, raisonnement 1)');
  });
});

describe('période et accès', () => {
  it('période en clair', () => {
    expect(
      periodText({
        periods: [{ period_start: '2026-12-01T00:00:00Z', period_end: '2026-12-31T00:00:00Z' }],
      } as LlmUsageHistory),
    ).toBe('du 1 déc. 2026 au 31 déc. 2026');
    expect(periodText(null)).toBe('');
  });

  it('accès IA terminé : droit LLM_ROUTER clos et plus d’offre', () => {
    const ended = [{ role: 'LLM_ROUTER', endedAt: '2026-12-01T00:00:00Z' }] as Entitlement[];
    expect(aiAccessEnded(ended, false)).toBe(true);
    expect(aiAccessEnded(ended, true)).toBe(false);
    expect(aiAccessEnded([], false)).toBe(false);
  });
});
