import { AbstractControl, FormControl, ValidatorFn } from '@angular/forms';

/**
 * La politique du backend, vérifiée côté client pour un retour immédiat (le serveur revérifie tout) :
 * email ≤ 254, mot de passe NIST SP 800-63B (12 à 128 caractères, pas de règle de composition,
 * différent de l'email), jetons de lien email : 43 caractères base64url.
 */

export const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
export const TOKEN_RE = /^[A-Za-z0-9_-]{43}$/;

export const PASSWORD_MIN = 12;
export const PASSWORD_MAX = 128;

/** Longueur en points de code (comme le backend), pas en unités UTF-16. */
export function lengthOf(value: string): number {
  return [...value].length;
}

export function isToken(value: string): boolean {
  return TOKEN_RE.test(value);
}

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
 * (que les navigateurs traitent comme une autorité), sinon accueil.
 */
export function safeReturnUrl(raw: string | null | undefined): string {
  if (!raw) return '/';
  if (!raw.startsWith('/') || raw.startsWith('//') || raw.startsWith('/\\')) return '/';
  return raw;
}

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
};

/** Le premier message d'erreur d'un champ, en français ; `server` porte le message du backend. */
export function fieldErrorText(control: AbstractControl): string | null {
  const errors = control.errors;
  if (!errors) return null;
  if (typeof errors['server'] === 'string') return errors['server'];
  const key = Object.keys(errors)[0] ?? '';
  return FIELD_MESSAGES[key] ?? 'Cette valeur n’est pas valide.';
}
