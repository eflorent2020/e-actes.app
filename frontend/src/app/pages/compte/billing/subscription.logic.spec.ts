import { describe, expect, it } from 'vitest';

import type { AccountProduct, BillingSubscription } from '../../../api/types';
import {
  baseOffers,
  changeEffect,
  creditOffers,
  ineligibleText,
  mainPrice,
  prorataEstimate,
  subscriptionLive,
} from './subscription.logic';

const plain = (s: string) => s.replace(/[  ]/g, ' ');
const product = (code: string, tier: number, ttc: number, family = 'BASE'): AccountProduct =>
  ({
    eligible: true,
    product: {
      code,
      displayName: code === 'ia' ? 'Cabinet — IA Essentiel' : 'Cabinet — sans IA',
      family,
      kind: family === 'BASE' ? 'SUBSCRIPTION' : 'ONE_OFF',
      tier,
      prices: [
        {
          id: code,
          amountTtcCents: ttc,
          billingInterval: family === 'BASE' ? 'MONTH' : 'NONE',
          trialDays: 90,
        },
      ],
    },
  }) as AccountProduct;
const byok = product('byok', 1, 2280);
const ia = product('ia', 2, 5880);
const sub = (s: Partial<BillingSubscription>): BillingSubscription =>
  ({
    id: 's',
    status: 'ACTIVE',
    tier: 1,
    amountTtcCents: 2280,
    currentPeriodStart: '2027-01-01T00:00:00Z',
    currentPeriodEnd: '2027-01-31T00:00:00Z',
    ...s,
  }) as BillingSubscription;
const mid = Date.parse('2027-01-16T00:00:00Z');

describe('changement d’offre', () => {
  it('prorata indicatif : moitié de la période → moitié de la différence ; jamais négatif', () => {
    expect(prorataEstimate(sub({}), mainPrice(ia)!, mid)).toBe(1800);
    expect(prorataEstimate(sub({ amountTtcCents: 5880 }), mainPrice(byok)!, mid)).toBe(0);
    expect(prorataEstimate(sub({ currentPeriodEnd: null }), mainPrice(ia)!, mid)).toBe(0);
  });

  it('montée : immédiate, prorata et prix mensuel dits, bouton explicite', () => {
    const e = changeEffect(sub({}), ia, mid);
    expect(e.kind).toBe('up');
    expect(plain(e.text)).toContain('environ 18,00 € TTC');
    expect(plain(e.text)).toContain('puis 58,80 € TTC par mois');
    expect(e.button).toBe('Passer à Cabinet — IA Essentiel maintenant');
  });

  it('descente : à la fin de la période, sort des crédits dit', () => {
    const e = changeEffect(sub({ tier: 2, amountTtcCents: 5880 }), byok, mid);
    expect(e.kind).toBe('down');
    expect(e.text).toContain('31 janv. 2027');
    expect(e.text).toContain('crédits IA achetés');
    expect(e.button).toContain('Programmer');
  });

  it('pendant l’essai : immédiat et sans frais', () => {
    const e = changeEffect(sub({ status: 'TRIALING', trialEnd: '2027-03-01T00:00:00Z' }), ia, mid);
    expect(e.kind).toBe('trial');
    expect(e.text).toContain('sans frais');
    expect(e.text).toContain('1 mars 2027');
  });
});

describe('offres', () => {
  it('base par niveau, recharges à part, raison d’inéligibilité', () => {
    const credits = product('credits', 1, 6000, 'LLM_CREDITS');
    expect(baseOffers([ia, credits, byok]).map((p) => p.product?.code)).toEqual(['byok', 'ia']);
    expect(creditOffers([ia, credits]).map((p) => p.product?.code)).toEqual(['credits']);
    expect(baseOffers(null)).toEqual([]);
    expect(ineligibleText('ROLE_REQUIRED')).toBe('Réservé à l’offre avec IA.');
    expect(ineligibleText(null)).toContain('pas disponible');
  });

  it('souscription confirmée par le serveur', () => {
    expect(subscriptionLive([sub({ id: 'x', status: 'TRIALING' })], 'x')).toBe(true);
    expect(subscriptionLive([sub({ id: 'x', status: 'CANCELED' })], 'x')).toBe(false);
    expect(subscriptionLive([], 'x')).toBe(false);
  });
});
