import { describe, expect, it } from 'vitest';

import type {
  Account,
  BillingInvoice,
  BillingSubscription,
  LlmUsageHistory,
  LlmWallet,
} from '../api/types';
import type { AccountBackup } from '../auth/api';
import {
  accountActions,
  creditsSentence,
  creditsState,
  currentSubscription,
  newDocuments,
  offerChip,
  tabBadges,
  trialDaysLeft,
} from './account-summary.logic';

const now = Date.parse('2026-12-28T12:00:00Z');
const sub = (s: Partial<BillingSubscription>): BillingSubscription =>
  ({
    family: 'BASE',
    product: 'Cabinet — IA Essentiel',
    status: 'ACTIVE',
    ...s,
  }) as BillingSubscription;
const usage = (allowance: number, spent: number): LlmUsageHistory =>
  ({
    periods: [
      {
        allowance_micro_eur: allowance,
        allowance_spent_micro_eur: spent,
        period_end: '2027-01-01T00:00:00Z',
      },
    ],
  }) as LlmUsageHistory;
const wallet = (spendable: number): LlmWallet => ({ spendable_micro_eur: spendable }) as LlmWallet;
const account = (a: Partial<Account> = {}): Account =>
  ({ email: 'a@b.fr', emailVerified: true, billing: { company: 'X' }, ...a }) as Account;
const none = creditsState(null, null);

describe('offre actuelle', () => {
  it('l’abonnement BASE vivant le plus récent ; résilié ou autre famille : ignoré', () => {
    const subs = [
      sub({ id: 'old', status: 'CANCELED', currentPeriodStart: '2026-12-01' }),
      sub({ id: 'credits', family: 'LLM_CREDITS', currentPeriodStart: '2026-12-20' }),
      sub({ id: 'a', currentPeriodStart: '2026-11-01' }),
      sub({ id: 'b', status: 'TRIALING', currentPeriodStart: '2026-12-10' }),
    ];
    expect(currentSubscription(subs)?.id).toBe('b');
    expect(currentSubscription([])).toBeNull();
    expect(currentSubscription(null)).toBeNull();
  });

  it('jours d’essai restants, et puce', () => {
    const trial = sub({ status: 'TRIALING', trialEnd: '2027-01-09T12:00:00Z' });
    expect(trialDaysLeft(trial, now)).toBe(12);
    expect(trialDaysLeft(sub({ status: 'TRIALING', trialEnd: '2026-12-01T00:00:00Z' }), now)).toBe(
      0,
    );
    expect(trialDaysLeft(sub({}), now)).toBeNull();
    expect(offerChip(null)).toEqual({ text: 'Sans abonnement', tone: 'neutral' });
    expect(offerChip(trial).text).toBe('Cabinet — IA Essentiel · essai jusqu’au 9 janv. 2027');
    expect(offerChip(sub({ status: 'PAST_DUE' })).tone).toBe('danger');
  });
});

describe('crédits IA', () => {
  it('inclus puis portefeuille ; < 10 % : low ; zéro : empty ; sans offre : none', () => {
    expect(creditsState(usage(20_000_000, 5_000_000), wallet(0))).toMatchObject({
      level: 'ok',
      includedLeft: 15_000_000,
    });
    expect(creditsState(usage(20_000_000, 19_000_000), wallet(500_000)).level).toBe('low');
    expect(creditsState(usage(20_000_000, 20_000_000), wallet(0)).level).toBe('empty');
    expect(creditsState(usage(20_000_000, 20_000_000), wallet(10_000_000)).level).toBe('ok');
    expect(none.level).toBe('none');
    expect(creditsState(null, wallet(3_000_000))).toMatchObject({
      level: 'ok',
      walletLeft: 3_000_000,
    });
  });
});

describe('actions à faire', () => {
  it('rien quand tout va bien', () => {
    expect(
      accountActions({ account: account(), subscription: sub({}), backup: null, credits: none }),
    ).toEqual([]);
  });

  it('par gravité : impayé et crédits épuisés d’abord', () => {
    const actions = accountActions({
      account: account({ billing: null, emailVerified: false }),
      subscription: sub({ status: 'PAST_DUE', graceUntil: '2027-01-05T00:00:00Z' }),
      backup: { confirmations: [{ id: 'c' }] } as unknown as AccountBackup,
      credits: creditsState(usage(1, 1), wallet(0)),
    });
    expect(actions.map((a) => a.id)).toEqual(['past-due', 'credits', 'backup', 'profile', 'email']);
    expect(actions[0].text).toContain('5 janv. 2027');
  });
});

describe('badges', () => {
  it('nouveaux documents depuis la dernière visite', () => {
    const inv = [
      { issuedAt: '2026-12-20T00:00:00Z' },
      { issuedAt: '2026-12-01T00:00:00Z' },
    ] as BillingInvoice[];
    expect(newDocuments(inv, '2026-12-10T00:00:00Z')).toBe(1);
    expect(newDocuments(inv, null)).toBe(0);
  });

  it('textes des onglets', () => {
    const badges = tabBadges({
      account: account({ billing: null }),
      subscription: sub({ status: 'TRIALING', trialEnd: '2027-01-09T12:00:00Z' }),
      backup: null,
      credits: creditsState(usage(20_000_000, 19_000_000), wallet(0)),
      newInvoices: 2,
      now,
    });
    expect(badges).toEqual({
      assistant: '< 10 %',
      subscription: 'Essai · J-12',
      invoices: '2 nouveaux',
      backup: null,
      profile: 'à compléter',
    });
  });
});

describe('creditsSentence', () => {
  const plain = (t: string) => t.replace(/[\u00a0\u202f]/g, ' ');
  it('inclus puis crédits achetés, inclus seuls, achetés seuls, épuisés, sans offre', () => {
    expect(
      plain(creditsSentence(creditsState(usage(20_000_000, 12_400_000), wallet(4_800_000)))),
    ).toBe(
      '12,40 € restants : 7,60 € inclus jusqu’au 1 janv. 2027 puis 4,80 € de crédits achetés.',
    );
    expect(plain(creditsSentence(creditsState(usage(20_000_000, 0), wallet(0))))).toBe(
      '20,00 € restants, inclus dans votre offre jusqu’au 1 janv. 2027.',
    );
    expect(plain(creditsSentence(creditsState(null, wallet(3_000_000))))).toBe(
      '3,00 € de crédits achetés restants.',
    );
    expect(creditsSentence(creditsState(usage(1, 1), wallet(0)))).toBe('Crédits épuisés.');
    expect(creditsSentence(none)).toBe('Aucun crédit IA sur ce compte.');
  });
});
