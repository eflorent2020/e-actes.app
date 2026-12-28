import { describe, expect, it } from 'vitest';

import { filtersFromQuery, filtersToQuery, parisDay, periodRange } from './filters';

const now = new Date('2026-12-28T23:30:00Z'); // déjà le 29 à Paris

describe('périodes (jour de Paris)', () => {
  it('le jour de Paris, pas celui d’UTC', () => {
    expect(parisDay(now)).toBe('2026-12-29');
  });

  it('préréglages', () => {
    expect(periodRange('7j', now)).toEqual({ from: '2026-12-23', to: '2026-12-29' });
    expect(periodRange('30j', now)).toEqual({ from: '2026-11-30', to: '2026-12-29' });
    expect(periodRange('mois', now)).toEqual({ from: '2026-12-01', to: '2026-12-29' });
    expect(periodRange('mois-precedent', now)).toEqual({ from: '2026-11-01', to: '2026-11-30' });
    expect(periodRange('12m', now)).toEqual({ from: '2026-01-01', to: '2026-12-29' });
  });

  it('mois précédent en mars : février, année bissextile comprise', () => {
    expect(periodRange('mois-precedent', new Date('2028-03-10T12:00:00Z'))).toEqual({
      from: '2028-02-01',
      to: '2028-02-29',
    });
    expect(periodRange('12m', new Date('2027-01-15T12:00:00Z')).from).toBe('2026-02-01');
  });
});

describe('filtres ↔ adresse', () => {
  it('défauts : 30 jours, sans statut ni recherche', () => {
    const f = filtersFromQuery({}, now);
    expect(f).toMatchObject({ period: '30j', status: null, q: '' });
    expect(filtersToQuery(f)).toEqual({ periode: null, du: null, au: null, statut: null, q: null });
  });

  it('période personnalisée valide, conservée dans l’adresse', () => {
    const f = filtersFromQuery({ periode: 'perso', du: '2026-01-01', au: '2026-03-31' }, now);
    expect(f).toMatchObject({ period: 'perso', from: '2026-01-01', to: '2026-03-31' });
    expect(filtersToQuery(f)).toMatchObject({
      periode: 'perso',
      du: '2026-01-01',
      au: '2026-03-31',
    });
  });

  it.each([
    { periode: 'perso', du: '2026-03-31', au: '2026-01-01' },
    { periode: 'perso', du: '01/01/2026', au: '2026-03-31' },
    { periode: 'perso' },
    { periode: 'inconnue' },
  ])('valeurs invalides → 30 jours (%j)', (query) => {
    expect(filtersFromQuery(query, now).period).toBe('30j');
  });

  it('statut et recherche (bornée, sans espaces autour)', () => {
    const f = filtersFromQuery({ statut: 'PAID', q: '  cabinet  ' }, now);
    expect(f.status).toBe('PAID');
    expect(f.q).toBe('cabinet');
    expect(filtersFromQuery({ q: 'x'.repeat(500) }, now).q).toHaveLength(200);
  });
});
