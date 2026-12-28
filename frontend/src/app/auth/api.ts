/**
 * Le contrat du backend, tel que décrit par `backend/src/main/resources/static/openapi.yaml`
 * (schemas Account, Problem, RegisterRequest…). L'API est same-origin : `/api/...`, cookie de
 * session HttpOnly `__Host-alex_session`, aucun token ne passe par JavaScript.
 */

// Les types du contrat générés depuis openapi.yaml (src/app/api/types) : la source de vérité.
export type { Account, BillingProfile, BillingRequest, Device, Role } from '../api/types';
export type { FieldError, ProblemBody as Problem } from '../api/api-error';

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

/**
 * Les paramètres que l'app de bureau met sur /autoriser (DESIGN.md §1), relayés tels quels à
 * POST /api/oauth/authorize/check et /authorize (schema AuthorizationRequest).
 */
export interface AuthorizationRequest {
  response_type: string;
  client_id: string;
  redirect_uri: string;
  code_challenge: string;
  code_challenge_method: string;
  state: string;
  /** Facultatif : un assistant MCP (Claude Code…) peut ne pas en envoyer (ressource par défaut du client). */
  resource?: string[];
  scope?: string;
  /** Exigé de l'app de bureau (DPoP) ; absent pour un assistant MCP (jetons bearer, mcp seulement). */
  dpop_jkt?: string;
}

/** Réponse de POST /api/oauth/authorize/check : ce que l'écran de consentement affiche. */
export interface AuthorizationPreview {
  clientName: string;
  resources: string[];
  scopes: string[];
  /**
   * Services demandés que l'offre du compte n'inclut pas encore : autorisés quand même (ils fonctionneront dès que
   * l'offre les inclura, sans nouvelle autorisation), signalés à l'utilisateur.
   */
  unavailable?: string[];
  /** Cet appareil (même clé) est déjà autorisé : cette autorisation complète et prolonge la sienne. */
  alreadyConnected: boolean;
}

/** Corps de POST /api/oauth/authorize : la demande, la décision et le nom de l'appareil. */
export interface AuthorizeBody extends AuthorizationRequest {
  approve: boolean;
  deviceName?: string;
}

export interface ResetPasswordRequest {
  token: string;
  newPassword: string;
}

/** Une opération destructrice demandée depuis un poste, en attente de confirmation sur le site. */
export interface BackupConfirmation {
  id: string;
  kind: 'REPLACE' | 'DELETE';
  status: 'PENDING' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED';
  expiresAt: string;
}

export interface BackupVaultView {
  displayLabel: string | null;
  createdAt: string;
  files: number;
  storedBytes: number;
  quotaBytes: number;
  pendingBytes: number;
  pendingUntil: string | null;
  lastCommitAt: string | null;
  lastCommitDevice: string | null;
  epoch: number;
  rotationRequired: boolean;
  oldObjects: number;
  reencryptBefore: string | null;
  headPrint: string | null;
  /** Dernière mise à jour d'un fichier de la sauvegarde (null si vide). */
  lastFileAt: string | null;
}

export interface BackupDeviceView {
  grantId: string;
  name: string;
  os: 'windows' | 'macos' | 'linux' | null;
  diskEncryption: 'ON' | 'OFF' | 'UNKNOWN' | null;
  lastPushAt: string | null;
  lastPullAt: string | null;
  headPrint: string | null;
  state: 'ok' | 'late' | 'resync' | 'never';
}

export interface BackupUsagePoint {
  day: string;
  storedBytes: number;
  uploadedBytes: number;
  downloadedBytes: number;
}

export interface BackupEventLine {
  kind: string;
  at: string;
  device: string | null;
  detail: string | null;
}

/** La sauvegarde sur la page du compte (GET /api/account/backup) : ce que le serveur en sait, ce qui attend l'avocat. */
export interface AccountBackup {
  mirror: boolean;
  confirmations: BackupConfirmation[];
  quarantine: {
    n: number;
    decision: 'PENDING' | 'RESTORE';
    files: number;
    since: string | null;
  } | null;
  vault: BackupVaultView | null;
  devices: BackupDeviceView[];
  usage: BackupUsagePoint[];
  events: BackupEventLine[];
  pairings: { deviceName: string; createdAt: string }[];
  /** Abonnement terminé : date d'effacement des sauvegardes (null sinon). */
  purgeAfter?: string | null;
}
