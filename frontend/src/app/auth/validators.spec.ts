import { FormControl } from '@angular/forms';
import { describe, expect, it } from 'vitest';

import {
  emailValidator,
  fieldErrorText,
  initialsOf,
  isToken,
  loginPasswordValidator,
  luhnValid,
  matchValidator,
  passwordPolicyValidator,
  passwordStrength,
  safeReturnUrl,
  siretValidator,
  sirenValidator,
  vatValidator,
} from './validators';

const control = (value: string) => new FormControl(value, { nonNullable: true });

describe('emailValidator (EMAIL_RE)', () => {
  it('exige une adresse', () => {
    expect(emailValidator(control(''))).toEqual({ required: true });
  });

  it('accepte une adresse ordinaire, espaces de bord tolérés', () => {
    expect(emailValidator(control('marie.durand@example.fr'))).toBeNull();
    expect(emailValidator(control('  marie@example.fr  '))).toBeNull();
  });

  it.each(['a@b', 'marie@', '@example.fr', 'marie durand@example.fr', 'marie@example.f'])(
    'refuse %j',
    (value) => {
      expect(emailValidator(control(value))).toEqual({ email: true });
    },
  );

  it('refuse plus de 254 caractères', () => {
    const value = `${'a'.repeat(244)}@example.fr`; // 255
    expect(emailValidator(control(value))).toEqual({ email: true });
  });
});

describe('isToken (TOKEN_RE, jetons des liens email)', () => {
  it('accepte 43 caractères base64url', () => {
    expect(isToken('A'.repeat(43))).toBe(true);
    expect(isToken(`${'a'.repeat(41)}-_`)).toBe(true);
  });

  it.each(['A'.repeat(42), 'A'.repeat(44), `${'A'.repeat(42)}+`, `${'A'.repeat(42)}=`])(
    'refuse %j',
    (value) => {
      expect(isToken(value)).toBe(false);
    },
  );
});

describe('passwordPolicyValidator (NIST, comme PasswordService.java)', () => {
  const validator = passwordPolicyValidator(() => 'Marie@Example.fr');

  it('exige un mot de passe', () => {
    expect(validator(control(''))).toEqual({ required: true });
  });

  it('refuse moins de 12 caractères, accepte 12 à 128', () => {
    expect(validator(control('a'.repeat(11)))).toEqual({ tooShort: true });
    expect(validator(control('a'.repeat(12)))).toBeNull();
    expect(validator(control('a'.repeat(128)))).toBeNull();
    expect(validator(control('a'.repeat(129)))).toEqual({ tooLong: true });
  });

  it('compte en points de code, pas en unités UTF-16', () => {
    // U+1F510 hors du BMP : 2 unités UTF-16 par caractère, 1 point de code.
    const lock = '\u{1F510}';
    expect(validator(control(lock.repeat(6)))).toEqual({ tooShort: true });
    expect(validator(control(lock.repeat(12)))).toBeNull();
  });

  it('refuse l’adresse email, sans casse ni espaces de bord', () => {
    expect(validator(control('  marie@example.fr  '))).toEqual({ sameAsEmail: true });
  });
});

describe('loginPasswordValidator', () => {
  it('pas de minimum à la connexion, seulement un maximum', () => {
    expect(loginPasswordValidator(control(''))).toEqual({ required: true });
    expect(loginPasswordValidator(control('court'))).toBeNull();
    expect(loginPasswordValidator(control('a'.repeat(129)))).toEqual({ tooLong: true });
  });
});

describe('matchValidator', () => {
  it('compare à la valeur courante de l’autre champ', () => {
    const password = control('une phrase longue');
    const validator = matchValidator(password);
    expect(validator(control('une phrase longue'))).toBeNull();
    expect(validator(control('autre chose'))).toEqual({ mismatch: true });
    password.setValue('changé');
    expect(validator(control('changé'))).toBeNull();
  });
});

describe('passwordStrength', () => {
  it('gradue la longueur seule', () => {
    expect(passwordStrength('').level).toBe(0);
    expect(passwordStrength('a'.repeat(11)).level).toBe(1);
    expect(passwordStrength('a'.repeat(12)).level).toBe(2);
    expect(passwordStrength('a'.repeat(16)).level).toBe(3);
    expect(passwordStrength('a'.repeat(24)).level).toBe(4);
  });
});

describe('safeReturnUrl (?retour= ne doit pas quitter le site)', () => {
  it.each([
    undefined,
    null,
    '',
    'https://evil.example',
    '//evil.example',
    '/\\evil.example',
    '/\t/evil.example',
    '/\n/evil.example',
    '/compte\\..\\x',
  ])('retombe sur l’accueil pour %j', (value) => {
    expect(safeReturnUrl(value)).toBe('/');
  });

  it('garde un chemin du site', () => {
    expect(safeReturnUrl('/fonctionnalites')).toBe('/fonctionnalites');
    expect(safeReturnUrl('/compte/connexion?x=1')).toBe('/compte/connexion?x=1');
  });
});

describe('initialsOf', () => {
  it.each([
    ['marie.durand@example.fr', 'MD'],
    ['jean@example.fr', 'J'],
    ['a_b-c@example.fr', 'AB'],
    ['@example.fr', '?'],
    ['', '?'],
  ])('%j → %j', (email, expected) => {
    expect(initialsOf(email)).toBe(expected);
  });
});

describe('fieldErrorText', () => {
  it('null sans erreur', () => {
    expect(fieldErrorText(control('x'))).toBeNull();
  });

  it('préfère le message du serveur, sinon le message français du code', () => {
    const withServer = control('x');
    withServer.setErrors({ server: 'Message du backend' });
    expect(fieldErrorText(withServer)).toBe('Message du backend');

    const tooShort = control('x');
    tooShort.setErrors({ tooShort: true });
    expect(fieldErrorText(tooShort)).toBe('Au moins 12 caractères.');

    const required = control('');
    required.setErrors({ required: true });
    expect(fieldErrorText(required)).toBe('Ce champ est requis.');
  });
});

describe('luhnValid', () => {
  it('la clé de contrôle, telle qu’INSEE la calcule', () => {
    expect(luhnValid('123456782')).toBe(true);
    expect(luhnValid('552032534')).toBe(true);
    expect(luhnValid('12345678210001')).toBe(true);
  });

  it.each(['123456789', '448746757', '000000001', '12345678'])(
    'refuse %j, qui ressemble à un numéro valide',
    (value) => {
      expect(luhnValid(value)).toBe(false);
    },
  );

  it('refuse ce qui n’est pas que des chiffres', () => {
    expect(luhnValid('12A456782')).toBe(false);
    expect(luhnValid('')).toBe(false);
  });
});

describe('sirenValidator, siretValidator, vatValidator', () => {
  /** Le SIRET se valide contre le SIREN saisi à côté : le validateur lit un getter. */
  const siretFor = (siren: string) => siretValidator(() => siren);

  it('accepte un SIREN avec ses séparateurs', () => {
    expect(sirenValidator(control('123456782'))).toBeNull();
    expect(sirenValidator(control(' 123 456 782 '))).toBeNull();
    expect(sirenValidator(control('123.456.782'))).toBeNull();
    expect(sirenValidator(control('123-456-782'))).toBeNull();
  });

  it('demande le SIREN, puis sa forme et sa clé', () => {
    expect(sirenValidator(control(''))).toEqual({ required: true });
    expect(sirenValidator(control('12345678'))).toEqual({ siren: true });
    expect(sirenValidator(control('123456789'))).toEqual({ siren: true });
    expect(sirenValidator(control('12A456782'))).toEqual({ siren: true });
  });

  it('un SIRET facultatif, plus long, et fils de son SIREN', () => {
    expect(siretFor('123456782')(control(''))).toBeNull();
    expect(siretFor('123456782')(control('   '))).toBeNull();
    expect(siretFor('123456782')(control('123 456 782 10001'))).toBeNull();
    expect(siretFor('123456782')(control('12345678210002'))).toEqual({ siret: true });
    expect(siretFor('123456782')(control('55203253410009'))).toEqual({ siretMismatch: true });
  });

  it('une TVA à la forme française', () => {
    expect(vatValidator(control(''))).toBeNull();
    expect(vatValidator(control('fr 72 123 456 782'))).toBeNull();
    expect(vatValidator(control('FR72123456782'))).toBeNull();
    expect(vatValidator(control('DE123456789'))).toEqual({ vat: true });
    expect(vatValidator(control('72123456782'))).toEqual({ vat: true });
  });

  it('les messages français de ces codes', () => {
    const sirenControl = control('x');
    sirenControl.setErrors({ siren: true });
    expect(fieldErrorText(sirenControl)).toBe(
      'Un SIREN comporte 9 chiffres, et sa clé de contrôle doit être juste.',
    );
    const mismatch = control('x');
    mismatch.setErrors({ siretMismatch: true });
    expect(fieldErrorText(mismatch)).toBe('Ce SIRET ne commence pas par le SIREN saisi.');
  });
});
