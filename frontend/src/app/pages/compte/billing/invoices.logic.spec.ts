import { describe, expect, it } from 'vitest';

import type { BillingInvoice, BillingOrder } from '../../../api/types';
import {
  filterInvoices,
  filtersFromQuery,
  invoiceYears,
  orderReturnText,
  orderSettled,
  totals,
} from './invoices.logic';

const inv = (number: string, issuedAt: string, ht: number, kind = 'INVOICE'): BillingInvoice =>
  ({
    number,
    issuedAt,
    kind,
    totalHtCents: ht,
    totalVatCents: ht / 5,
    totalTtcCents: ht * 1.2,
  }) as BillingInvoice;

const list = [
  inv('F2027-000002', '2027-02-01T10:00:00Z', 4900),
  inv('AV2027-000001', '2027-01-15T10:00:00Z', 1000, 'CREDIT_NOTE'),
  inv('F2027-000001', '2027-01-01T10:00:00Z', 5000),
  inv('F2026-000009', '2026-12-31T23:30:00Z', 4900), // 1er janvier 2027 à Paris
  inv('F2026-000008', '2026-06-01T10:00:00Z', 4900),
];

describe('factures', () => {
  it('années au fuseau de Paris, la plus récente d’abord', () => {
    expect(invoiceYears(list)).toEqual([2027, 2026]);
  });

  it('filtres de l’adresse : année par défaut la plus récente, « toutes », type, numéro', () => {
    const years = invoiceYears(list);
    expect(filtersFromQuery({}, years)).toEqual({ year: 2027, kind: null, q: '' });
    expect(filtersFromQuery({ annee: '1999' }, years).year).toBe(2027);
    expect(filtersFromQuery({ annee: 'toutes', type: 'avoir', q: ' av2027 ' }, years)).toEqual({
      year: null,
      kind: 'CREDIT_NOTE',
      q: 'AV2027',
    });
    expect(filterInvoices(list, { year: 2027, kind: null, q: '' })).toHaveLength(4);
    expect(filterInvoices(list, { year: null, kind: 'CREDIT_NOTE', q: '' })).toHaveLength(1);
    expect(filterInvoices(list, { year: null, kind: null, q: 'F2026' })).toHaveLength(2);
  });

  it('totaux de l’année, avoirs déduits', () => {
    const y2027 = filterInvoices(list, { year: 2027, kind: null, q: '' });
    expect(totals(y2027)).toEqual({
      ht: 4900 + 5000 + 4900 - 1000,
      vat: 980 + 1000 + 980 - 200,
      ttc: 5880 + 6000 + 5880 - 1200,
    });
    expect(totals([])).toEqual({ ht: 0, vat: 0, ttc: 0 });
  });
});

describe('retour de paiement', () => {
  const order = (status: string) =>
    ({ status, product: 'Crédits IA — recharge 50 €' }) as BillingOrder;
  it('terminée ou non', () => {
    expect(orderSettled(order('PENDING_PAYMENT'))).toBe(false);
    expect(orderSettled(order('PAID'))).toBe(true);
    expect(orderSettled(order('FAILED'))).toBe(true);
  });

  it('texte selon l’état et le délai', () => {
    expect(orderReturnText(order('PAID'), false).kind).toBe('ok');
    expect(orderReturnText(order('FAILED'), false).kind).toBe('error');
    expect(orderReturnText(order('PENDING_PAYMENT'), false).text).toContain('Nous attendons');
    expect(orderReturnText(order('PENDING_PAYMENT'), true).text).toContain('nous vous écrivons');
    expect(orderReturnText(null, false).kind).toBe('info');
  });
});
