import { describe, expect, it } from 'vitest';

import { mfaReaction } from './mfa.interceptor';

describe('mfaReaction', () => {
  it('401 MFA_REQUIRED → étape « code »', () => {
    expect(mfaReaction('/api/admin/users', 401, { code: 'MFA_REQUIRED' })).toBe('verify');
  });

  it('403 MFA_ENROLLMENT_REQUIRED → inscription', () => {
    expect(mfaReaction('/api/admin/users', 403, { code: 'MFA_ENROLLMENT_REQUIRED' })).toBe(
      'enroll',
    );
  });

  it('les appels /auth/otp/* gèrent leurs erreurs eux-mêmes', () => {
    expect(mfaReaction('/api/auth/otp/step-up', 401, { code: 'MFA_REQUIRED' })).toBe('none');
  });

  it('toute autre erreur : rien', () => {
    expect(mfaReaction('/api/account', 401, { code: 'UNAUTHENTICATED' })).toBe('none');
    expect(mfaReaction('/api/account', 403, { code: 'STEP_UP_REQUIRED' })).toBe('none');
    expect(mfaReaction('/api/account', 500, 'html')).toBe('none');
    expect(mfaReaction('/api/account', 401, null)).toBe('none');
  });
});
