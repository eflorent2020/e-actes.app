/**
 * Le contrat du backend, tel que décrit par `backend/src/main/resources/static/openapi.yaml`
 * (schemas Account, Problem, RegisterRequest…). L'API est same-origin : `/api/...`, cookie de
 * session HttpOnly `__Host-eactes_session`, aucun token ne passe par JavaScript.
 */

export type Role = 'USER' | 'ADMIN' | 'CUSTOMER' | 'FREEBIE';

/** Le profil de facturation (eactes.billing_profile) : numéros stockés sans séparateur, TVA en majuscules. */
export interface BillingProfile {
  company: string;
  address: string;
  siren: string;
  siret: string | null;
  vatNumber: string | null;
  updatedAt: string;
}

/** Corps de PUT /api/account/billing : le profil entier, les optionnels peuvent être vides. */
export interface BillingRequest {
  company: string;
  address: string;
  siren: string;
  siret: string | null;
  vatNumber: string | null;
}

/** L'utilisateur connecté, tel qu'il se voit lui-même (GET /api/account, POST /api/auth/login). */
export interface Account {
  id: string;
  email: string;
  roles: Role[];
  locale: 'fr' | 'en';
  emailVerified: boolean;
  createdAt: string;
  passwordChangedAt?: string;
  /** Toujours présent dans la réponse ; null tant que l'avocat n'a rien saisi. */
  billing: BillingProfile | null;
}

/** RFC 9457 : détails de problème, avec un `code` stable côté machine. */
export interface Problem {
  type: string;
  title: string;
  status: number;
  code: string;
  detail?: string;
  errors?: FieldError[];
}

export interface FieldError {
  field: string;
  code: string;
  message?: string;
}

/** Corps des requêtes (schemas openapi.yaml). */
export interface RegisterRequest {
  email: string;
  password: string;
  locale: 'fr' | 'en';
  acceptTerms: true;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface ResetPasswordRequest {
  token: string;
  newPassword: string;
}
