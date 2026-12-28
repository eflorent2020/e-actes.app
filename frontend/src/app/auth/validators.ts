import { AbstractControl, FormControl, ValidatorFn } from '@angular/forms';

/**
 * La politique du backend, vérifiée côté client pour un retour immédiat (le serveur revérifie tout) :
 * email ≤ 254, mot de passe NIST SP 800-63B (12 à 128 caractères, pas de règle de composition,
 * différent de l'email), jetons de lien email : 43 caractères base64url.
 */

export const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
export const TOKEN_RE = /^[A-Za-z0-9_-]{43}$/;
export const SIREN_RE = /^\d{9}$/;
export const SIRET_RE = /^\d{14}$/;
export const VAT_RE = /^FR\d{2}[0-9A-Z]{9}$/;

export const PASSWORD_MIN = 12;
export const PASSWORD_MAX = 128;

/** Longueur en points de code (comme le backend), pas en unités UTF-16. */
export function lengthOf(value: string): number {
  return [...value].length;
}

/** Une date d'API en français long : « 21 décembre 2026 à 19:45 ». */
export function textStamp(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return new Intl.DateTimeFormat('fr-FR', { dateStyle: 'long', timeStyle: 'short' }).format(date);
}

export function isToken(value: string): boolean {
  return TOKEN_RE.test(value);
}

/** Les séparateurs qu'un cabinet tape (448 746 757, 448.746.757) et que le backend retire aussi. */
export function onlyDigits(value: string): string {
  return value.replace(/[\s.,-/]+/g, '');
}

/** Clé de Luhn (mod 10) : celle d'INSEE sur un SIREN comme sur un SIRET, la même que côté backend. */
export function luhnValid(value: string): boolean {
  if (!/^\d+$/.test(value)) return false;
  let sum = 0;
  for (let i = 0; i < value.length; i++) {
    const typed = Number(value.at(value.length - 1 - i));
    const doubled = i % 2 === 1 ? typed * 2 : typed;
    sum += doubled > 9 ? doubled - 9 : doubled;
  }
  return sum % 10 === 0;
}

/** Un SIREN est exigé ; saisi avec ou sans séparateurs, le serveur tranche en dernier. */
export const sirenValidator: ValidatorFn = (control: AbstractControl) => {
  const value = onlyDigits(String(control.value ?? ''));
  if (!value) return { required: true };
  return SIREN_RE.test(value) && luhnValid(value) ? null : { siren: true };
};

/** SIRET optionnel : 14 chiffres, leur propre clé, et le SIREN en tête. */
export function siretValidator(siren: () => string): ValidatorFn {
  return (control: AbstractControl) => {
    const value = onlyDigits(String(control.value ?? ''));
    if (!value) return null;
    if (!SIRET_RE.test(value) || !luhnValid(value)) return { siret: true };
    return value.startsWith(onlyDigits(siren())) ? null : { siretMismatch: true };
  };
}

/** Numéro de TVA intracommunautaire, optionnel, forme française seulement. */
export const vatValidator: ValidatorFn = (control: AbstractControl) => {
  const value = onlyDigits(String(control.value ?? '')).toUpperCase();
  if (!value) return null;
  return VAT_RE.test(value) ? null : { vat: true };
};

/** Texte obligatoire. La longueur est bornée par `maxlength` sur le champ, et par le backend (160, 500). */
export const notEmptyValidator: ValidatorFn = (control: AbstractControl) =>
  String(control.value ?? '').trim() ? null : { required: true };

export const emailValidator: ValidatorFn = (control: AbstractControl) => {
  const value = String(control.value ?? '').trim();
  if (!value) return { required: true };
  if (value.length > 254 || !EMAIL_RE.test(value)) return { email: true };
  return null;
};

/** Connexion : pas de politique de longueur minimale, seulement un maximum (le compte existe déjà). */
export const loginPasswordValidator: ValidatorFn = (control: AbstractControl) => {
  const value = String(control.value ?? '');
  if (!value) return { required: true };
  if (lengthOf(value) > PASSWORD_MAX) return { tooLong: true };
  return null;
};

/** Création et réinitialisation : la politique complète. `email` est lu à la validation. */
export function passwordPolicyValidator(email: () => string): ValidatorFn {
  return (control: AbstractControl) => {
    const value = String(control.value ?? '');
    if (!value) return { required: true };
    const length = lengthOf(value);
    if (length < PASSWORD_MIN) return { tooShort: true };
    if (length > PASSWORD_MAX) return { tooLong: true };
    if (value.trim().toLowerCase() === email().trim().toLowerCase()) return { sameAsEmail: true };
    return null;
  };
}

/** Confirmation : doit être identique à l'autre champ (relire sa valeur à chaque validation). */
export function matchValidator(other: FormControl<string>): ValidatorFn {
  return (control: AbstractControl) => (control.value === other.value ? null : { mismatch: true });
}

export interface Strength {
  /** 0 : vide, 1 : trop court, 2 : correct, 3 : bon, 4 : excellent. */
  level: 0 | 1 | 2 | 3 | 4;
  label: string;
}

/** NIST : la longueur fait la force, pas la composition. Une phrase longue vaut mieux. */
export function passwordStrength(value: string): Strength {
  const length = lengthOf(value);
  if (length === 0) return { level: 0, label: '' };
  if (length < PASSWORD_MIN) return { level: 1, label: 'Trop court' };
  if (length < 16) return { level: 2, label: 'Correct' };
  if (length < 24) return { level: 3, label: 'Bon' };
  return { level: 4, label: 'Excellent' };
}

/**
 * `?retour=` ne doit mener qu'à une page du site : un chemin absolu, jamais `//hôte` ni `/\hôte`
 * (que les navigateurs traitent comme une autorité), ni caractère de contrôle ou barre oblique inverse, sinon
 * accueil.
 */
export function safeReturnUrl(raw: string | null | undefined): string {
  if (!raw) return '/';
  if (!raw.startsWith('/') || raw.startsWith('//') || raw.startsWith('/\\')) return '/';
  // Les navigateurs retirent tabulations et retours à la ligne d'une URL : « /\t/hôte » deviendrait « //hôte ».
  if (CONTROL_OR_BACKSLASH.test(raw)) return '/';
  return raw;
}

const CONTROL_OR_BACKSLASH = /[\u0000-\u001f\u007f\\]/;

/** « marie.durand@… » → « MD » : les deux premières initiales de la partie locale. */
export function initialsOf(email: string): string {
  const local = email.split('@')[0] ?? '';
  const parts = local.split(/[._-]+/).filter(Boolean);
  const letters = parts.slice(0, 2).map((part) => part.charAt(0).toUpperCase());
  return letters.join('') || '?';
}

const FIELD_MESSAGES: Record<string, string> = {
  required: 'Ce champ est requis.',
  email: 'Cette adresse email n’est pas valide.',
  tooShort: `Au moins ${PASSWORD_MIN} caractères.`,
  tooLong: `Au plus ${PASSWORD_MAX} caractères.`,
  sameAsEmail: 'Le mot de passe ne peut pas être votre adresse email.',
  mismatch: 'Les deux mots de passe ne correspondent pas.',
  acceptTerms: 'Vous devez accepter les conditions pour créer un compte.',
  siren: 'Un SIREN comporte 9 chiffres, et sa clé de contrôle doit être juste.',
  siret: 'Un SIRET comporte 14 chiffres, et sa clé de contrôle doit être juste.',
  siretMismatch: 'Ce SIRET ne commence pas par le SIREN saisi.',
  vat: 'Un numéro de TVA français est FR, 2 chiffres, puis les 9 chiffres du SIREN.',
};

/** Le premier message d'erreur d'un champ, en français ; `server` porte le message du backend. */
export function fieldErrorText(control: AbstractControl): string | null {
  const errors = control.errors;
  if (!errors) return null;
  if (typeof errors['server'] === 'string') return errors['server'];
  const key = Object.keys(errors)[0] ?? '';
  return FIELD_MESSAGES[key] ?? 'Cette valeur n’est pas valide.';
}
