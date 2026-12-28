import { describe, expect, it } from 'vitest';

import { qrPath, recoveryCode, recoveryCodesFile, totpDigits, unlockTime } from './otp-code';

describe('totpDigits (regex → tests requis)', () => {
  it('accepte 6 chiffres, espaces collés compris', () => {
    expect(totpDigits('123456')).toBe('123456');
    expect(totpDigits('123 456')).toBe('123456');
    expect(totpDigits(' 12 34 56 \n')).toBe('123456');
  });

  it.each(['', '12345', '1234567', '12a456', '١٢٣٤٥٦'])('refuse %j', (raw) => {
    expect(totpDigits(raw)).toBeNull();
  });
});

describe('recoveryCode', () => {
  it('normalise casse, espaces et tiret', () => {
    expect(recoveryCode('ABCDE-FGHJK')).toBe('ABCDE-FGHJK');
    expect(recoveryCode('abcde fghjk')).toBe('ABCDE-FGHJK');
    expect(recoveryCode('abcdefghjk')).toBe('ABCDE-FGHJK');
  });

  it.each(['', 'ABCDE-FGHJ', 'ABCDE-FGHJ1', 'ABCD0-FGHJK', '123456'])('refuse %j', (raw) => {
    expect(recoveryCode(raw)).toBeNull();
  });
});

describe('qrPath', () => {
  it('un carré par module noir, aux bonnes coordonnées', () => {
    expect(
      qrPath([
        [true, false],
        [false, true],
      ]),
    ).toBe('M0 0h1v1h-1zM1 1h1v1h-1z');
    expect(qrPath([[false]])).toBe('');
  });
});

describe('unlockTime / recoveryCodesFile', () => {
  it('heure de Paris', () => {
    expect(unlockTime(900, new Date('2026-12-28T17:00:00Z'))).toBe('18:15');
  });

  it('le fichier porte le compte, la date et un code par ligne', () => {
    const text = recoveryCodesFile(
      ['AAAAA-BBBBB', 'CCCCC-DDDDD'],
      'admin@cabinet.fr',
      new Date('2026-12-28T12:00:00Z'),
    );
    expect(text).toContain('admin@cabinet.fr');
    expect(text).toContain('28/12/2026');
    expect(text.split('\n')).toContain('CCCCC-DDDDD');
  });
});
