# CONCEPTION — Double authentification des administrateurs (TOTP)

Statut : **proposition** (à valider avant implémentation) · Périmètre : `backend/` (Java), contrat d'API pour le
site · Date : 2026-12-28

Les API d'administration (`/admin/**`) donnent accès à l'argent (remboursements, avoirs, gestes commerciaux), aux
secrets (clés des fournisseurs, identifiants de la plateforme de facturation électronique) et aux droits des
comptes. Elles exigent désormais un **second facteur** : un **code à usage unique basé sur le temps** (TOTP,
RFC 6238), produit par une application d'authentification (Google Authenticator, Microsoft Authenticator, Aegis,
1Password, Bitwarden…).

**Ne concerne que les comptes `ADMIN`.** Les autres comptes, l'application de bureau (jetons DPoP) et les clés
`alx_` ne changent pas.

Documents liés : [`CONCEPTION-model-router.md`](CONCEPTION-model-router.md) et
[`CONCEPTION-facturation.md`](CONCEPTION-facturation.md) — leurs « actions sensibles ⚿ » utilisent la
**re-vérification** décrite ici (§A5), qui remplace la confirmation du mot de passe envisagée jusque-là.

---

## A1. Décisions

| Sujet | Décision |
|---|---|
| Facteur | **TOTP** (RFC 6238) : HMAC-SHA1, 6 chiffres, pas de 30 s, tolérance ± 1 pas. Pas de SMS ni de code par e-mail (interceptables). WebAuthn / clés de sécurité : plus tard. |
| Qui | Tout compte qui a le rôle `ADMIN` ; **obligatoire** pour accéder à `/admin/**`. |
| Quand | À la **connexion** (session vérifiée), **toutes les 12 h** pour l'admin, et **re-vérification** de moins de 5 min pour chaque action sensible ⚿. |
| Secours | 10 **codes de récupération** à usage unique, affichés une seule fois ; réinitialisation par un autre admin ; procédure serveur documentée s'il n'y a qu'un admin. |
| Implémentation | Sans dépendance : HMAC de la JDK, encodage Base32 écrit dans le projet ; le QR code est dessiné par le site à partir de l'URI `otpauth://`. |

## A2. Parcours

**Inscription** (une fois, ou pour changer d'appareil)
1. L'admin connecté ouvre « Sécurité du compte » ; `POST /auth/otp/enroll {password}` (mot de passe redemandé) →
   `{otpauthUri, secretBase32, expiresAt}` ; le site affiche le QR code et le secret à saisir à la main.
2. L'admin scanne, puis saisit le code affiché : `POST /auth/otp/enroll/confirm {code}` → facteur **actif**, la
   session courante est vérifiée, et la réponse contient **10 codes de récupération affichés une seule fois**
   (téléchargement texte proposé par le site).
3. E-mail `ADMIN_OTP_ENABLED` à l'admin et à tous les admins.

Une inscription non confirmée expire après 10 minutes. Changer d'appareil = refaire l'inscription, ce qui exige
une **re-vérification** avec l'ancien facteur (ou un code de récupération) ; l'ancien secret reste valable jusqu'à
la confirmation du nouveau.

**Connexion d'un admin**
1. `POST /auth/login {email, password}` (existant) : pour un admin avec facteur actif, la session est créée **en
   attente** (`mfa_verified_at` nul) et la réponse indique `{"mfaRequired": true}`.
2. `POST /auth/otp/verify {code}` (ou `{recoveryCode}`) → session vérifiée.
3. Une session en attente ne donne accès qu'à : `/auth/otp/*`, `/auth/logout`, `/auth/csrf`, `GET /account` (pour
   que le site sache où il en est). Tout le reste répond `401 MFA_REQUIRED`.

**Admin sans facteur** (premier déploiement, nouvel admin) : la connexion aboutit, l'espace client fonctionne,
mais `/admin/**` répond `403 MFA_ENROLLMENT_REQUIRED` jusqu'à l'inscription. Le site redirige vers l'inscription.

**Re-vérification avant une action sensible ⚿**
1. L'action répond `403 STEP_UP_REQUIRED` si la dernière re-vérification date de plus de 5 minutes.
2. Le site ouvre une fenêtre « Code de l'application d'authentification », envoie `POST /auth/otp/step-up {code}` →
   `{validUntil}`, puis **rejoue** la requête.
3. Une re-vérification vaut pour toutes les actions sensibles de la session pendant 5 minutes.

**Session admin de longue durée** : `/admin/**` exige une vérification de moins de 12 h (`admin.mfa.max-age`) ;
au-delà, `401 MFA_REQUIRED` et nouvelle saisie du code (la session n'est pas fermée).

## A3. Secours et réinitialisation

- **Code de récupération** : accepté à la connexion et à la re-vérification, à usage unique ; e-mail
  `ADMIN_OTP_RECOVERY_USED` à chaque usage, avec le nombre de codes restants ; à 2 restants, l'admin est invité à
  en régénérer (`POST /auth/otp/recovery-codes`, re-vérification exigée, les anciens sont invalidés).
- **Appareil perdu, plus de codes** : un **autre admin** réinitialise : `DELETE /admin/users/{id}/otp` (sa propre
  re-vérification exigée, motif obligatoire) ; les sessions de l'admin réinitialisé sont fermées ; il se
  reconnecte et se réinscrit ; e-mail à tous les admins.
- **Un seul admin** : procédure serveur dans `DEPLOY.md` (requête SQL sur la base, accès au serveur requis) ; elle
  est tracée en ajoutant une ligne dans `admin_event`.
- Un admin ne peut pas **désactiver** son facteur (il ne peut que le remplacer) tant qu'il a le rôle `ADMIN`.
- Retrait du rôle `ADMIN` : facteur conservé (sans effet) ; il redevient exigé si le rôle revient.

## A4. Sécurité

- **Secret** : 20 octets aléatoires (160 bits), chiffré en base (AES-256-GCM, clé `ALEX_OTP_MASTER_KEY`, `kid`
  pour la rotation, AAD = `user_id`) ; **jamais renvoyé** après l'inscription.
- **Rejeu** : le dernier pas de temps accepté est enregistré (`last_used_step`) ; un code d'un pas égal ou
  antérieur est refusé, même valide (un code intercepté ne sert pas deux fois).
- **Comparaison** à temps constant ; tolérance ± 1 pas (dérive d'horloge du téléphone) ; horloge serveur `Clock`
  (testable avec `MutableClock`).
- **Force brute** : 5 échecs en 5 minutes → facteur verrouillé 15 minutes (`429 OTP_LOCKED`, `Retry-After`) ;
  e-mail `ADMIN_OTP_FAILURES` à l'admin ; compteur en base (survit au redémarrage) en plus du `RateLimiter`.
- **Codes de récupération** : 10 codes de 10 caractères (Base32, ~50 bits), **hachés** comme les mots de passe
  (`PasswordService`), comparés un à un.
- **Sessions** : l'état de vérification est porté par la session serveur (`user_session`), jamais par le
  navigateur ; la vérification et la re-vérification renouvellent l'identifiant de session (pas de fixation).
- `/admin/**` n'est accessible **que** par la session du site (jamais par un jeton DPoP ni une clé `alx_`).
- Toute opération sur le facteur (inscription, remplacement, réinitialisation, codes régénérés, verrouillage) est
  tracée dans `admin_event` et notifiée par e-mail.
- Les codes saisis ne sont jamais journalisés.

## A5. Re-vérification des actions sensibles (⚿)

Remplace la confirmation du mot de passe (`X-Confirm-Password`) prévue dans les deux documents de conception :
- un attribut `@SensitiveAdminAction` sur les méthodes des contrôleurs admin concernées ;
- un intercepteur vérifie `mfa_step_up_at > now − admin.mfa.step-up-ttl` (5 min) sur la session, sinon
  `403 STEP_UP_REQUIRED` ;
- la liste des actions ⚿ est celle des deux documents (clés et identifiants, prix, marges, remboursements, avoirs,
  gestes, ajustements, droits accordés à la main, IA offerte, vendeur, réinitialisation du facteur d'un autre
  admin) ; elle est vérifiée par un test qui parcourt les routes `/admin/**` annotées ;
- e-mail `ADMIN_SENSITIVE_ACTION` à tous les admins, inchangé.

## A6. API (contrat pour le site)

Toutes en session + CSRF. Erreurs RFC 9457 avec `code` stable.

| Méthode et route | Accès | Corps → Réponse |
|---|---|---|
| `POST /auth/login` (existant, étendu) | public | `{email, password}` → `200 {mfaRequired: boolean}` (+ cookie de session) |
| `GET /auth/otp/status` | session (même en attente) | → `{required, enrolled, pendingEnrollment, sessionVerified, verifiedAt, verificationValidUntil, stepUpValidUntil, recoveryCodesRemaining, lockedUntil}` |
| `POST /auth/otp/verify` | session en attente ou expirée | `{code}` ou `{recoveryCode}` → `204` |
| `POST /auth/otp/step-up` | session vérifiée | `{code}` ou `{recoveryCode}` → `{validUntil}` |
| `POST /auth/otp/enroll` | admin connecté ; re-vérification si un facteur existe déjà | `{password}` → `{otpauthUri, secretBase32, expiresAt}` |
| `POST /auth/otp/enroll/confirm` | admin connecté | `{code}` → `{recoveryCodes: [10]}` (affichés une seule fois) |
| `DELETE /auth/otp/enroll` | admin connecté | annule une inscription en attente → `204` |
| `POST /auth/otp/recovery-codes` | re-vérification | → `{recoveryCodes: [10]}` (les anciens sont invalidés) |
| `GET /admin/users/{id}/otp` | admin vérifié | → `{enrolled, activatedAt, lastUsedAt, recoveryCodesRemaining, lockedUntil}` |
| `DELETE /admin/users/{id}/otp` | admin vérifié + re-vérification | `{reason}` → `204` (sessions de l'admin visé fermées) |
| `POST /admin/users/{id}/otp/unlock` | admin vérifié + re-vérification | lève un verrouillage → `204` |

`otpauthUri` : `otpauth://totp/alex-app.fr:<email>?secret=<BASE32>&issuer=alex-app.fr&algorithm=SHA1&digits=6&period=30`.

**Codes d'erreur** : `401 MFA_REQUIRED` (session en attente ou vérification de plus de 12 h), `403
MFA_ENROLLMENT_REQUIRED` (admin sans facteur), `403 STEP_UP_REQUIRED` (action ⚿ sans re-vérification récente),
`400 INVALID_OTP` (code faux, expiré ou déjà utilisé), `400 ENROLLMENT_EXPIRED`, `429 OTP_LOCKED` (avec
`Retry-After`), `409 OTP_ALREADY_ENROLLED` (inscription sans re-vérification alors qu'un facteur existe).

**Écrans du site** (story frontend) : étape « code » à la connexion d'un admin (avec lien « utiliser un code de
récupération ») ; page « Sécurité du compte » (inscription avec QR code, codes de récupération affichés une fois
et téléchargeables, régénération, changement d'appareil) ; fenêtre de re-vérification interceptant
`403 STEP_UP_REQUIRED` et rejouant la requête ; fiche admin d'un autre admin (état du facteur, réinitialisation,
déverrouillage) ; redirection vers l'inscription sur `403 MFA_ENROLLMENT_REQUIRED`.

## A7. Données

Migration **`V2__admin_otp.sql`** (phase A, livrée avant le routeur, dont les migrations commencent à `V3`) :

```sql
CREATE TABLE user_otp (
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    status text NOT NULL CHECK (status IN ('PENDING', 'ACTIVE')),
    secret_ciphertext bytea NOT NULL,
    secret_kid text NOT NULL,
    pending_secret_ciphertext bytea,            -- remplacement en cours (l'ancien reste valable)
    pending_expires_at timestamptz,
    last_used_step bigint NOT NULL DEFAULT 0,   -- anti-rejeu
    failed_count integer NOT NULL DEFAULT 0,
    failed_window_start timestamptz,
    locked_until timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    activated_at timestamptz,
    last_used_at timestamptz,
    CHECK ((pending_secret_ciphertext IS NULL) = (pending_expires_at IS NULL))
);

CREATE TABLE user_otp_recovery_code (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    code_hash text NOT NULL,                    -- même algorithme que les mots de passe
    created_at timestamptz NOT NULL DEFAULT now(),
    used_at timestamptz
);
CREATE INDEX user_otp_recovery_code_live ON user_otp_recovery_code (user_id) WHERE used_at IS NULL;

ALTER TABLE user_session ADD COLUMN mfa_verified_at timestamptz;
ALTER TABLE user_session ADD COLUMN mfa_step_up_at timestamptz;

-- journal des actions d'administration, commun à toutes les fonctions admin (routeur, facturation)
CREATE TABLE admin_event (id bigserial PRIMARY KEY, admin_id uuid, target text, action text, detail jsonb,
                          created_at timestamptz);
```

Les codes d'erreur suivent la convention du dépôt (`MFA_REQUIRED`, majuscules), comme les autres erreurs RFC 9457.

Réglages (`app_setting` s'il existe déjà, sinon `application.yml` puis migration vers `app_setting`) :
`admin.mfa.required` (vrai), `admin.mfa.max-age` (12 h), `admin.mfa.step-up-ttl` (5 min),
`admin.mfa.lockout` (5 échecs / 5 min → 15 min). Environnement : `ALEX_OTP_MASTER_KEY`.

## A8. Code

```
security/otp/
  Totp                  génération / vérification RFC 6238 (HMAC-SHA1, fenêtre, pas), sans dépendance
  Base32                encodage RFC 4648
  OtpSecretBox          chiffrement AES-GCM du secret (clé ALEX_OTP_MASTER_KEY, AAD = user_id)
  OtpService            inscription, confirmation, vérification, re-vérification, anti-rejeu, verrouillage,
                        codes de récupération
  OtpController         /auth/otp/*
  OtpAdminController    /admin/users/{id}/otp
  AdminMfaFilter        /admin/** : ADMIN + session vérifiée de moins de max-age, sinon 401 / 403
  SensitiveAdminAction  annotation + intercepteur de re-vérification (§A5)
```

Code existant à modifier : `AuthController.login` (session en attente, `mfaRequired`), `SessionRepository` et
`SessionAuthenticationFilter` (état de vérification, accès restreint d'une session en attente, renouvellement de
l'identifiant), `SecurityConfig` (`AdminMfaFilter` sur `/admin/**`), `AdminService` / `AdminController` et
`BackupAdminController` existants (protégés comme les nouveaux), `Outbox` / `MailTemplates` (`ADMIN_OTP_*`),
`openapi.yaml` (tag « Admin security »), `DEPLOY.md` (variable `ALEX_OTP_MASTER_KEY`, procédure de
réinitialisation à un seul admin), et les **aides de test** des tests admin existants (une méthode qui inscrit et
vérifie le facteur, pour que les tests actuels repassent).

## A9. Tests

- `Totp` : vecteurs de la RFC 6238 (annexe B, SHA-1), tolérance ± 1 pas, refus à ± 2, `Base32` (vecteurs RFC 4648).
- Anti-rejeu : un même code refusé la seconde fois ; un code du pas précédent refusé après un code du pas courant.
- Verrouillage : 5 échecs → `429 OTP_LOCKED`, levée après 15 min (horloge simulée) ou par un autre admin.
- Inscription : secret jamais relu ensuite ; expiration à 10 min ; confirmation avec un mauvais code refusée ;
  remplacement d'appareil (ancien secret valable jusqu'à confirmation) ; re-vérification exigée si un facteur
  existe.
- Connexion : admin avec facteur → session en attente, seules les routes permises répondent, `/admin/**` →
  `401 MFA_REQUIRED` ; après vérification → accès ; identifiant de session renouvelé.
- Admin sans facteur → `/admin/**` → `403 MFA_ENROLLMENT_REQUIRED`, espace client normal.
- Durée : vérification de plus de 12 h → `401 MFA_REQUIRED` sur `/admin/**`.
- Re-vérification : chaque route annotée ⚿ refuse sans re-vérification de moins de 5 min, accepte avec ; test qui
  liste les routes annotées et compare à la liste attendue.
- Codes de récupération : usage unique, e-mail à l'usage, régénération invalide les anciens.
- Réinitialisation par un autre admin : sessions de l'admin visé fermées, e-mails, `admin_event`.
- **Non-régression** : un compte non admin ne voit aucun changement (connexion, espace client, application de
  bureau, clés `alx_`) ; tous les tests admin existants repassent avec l'aide de test.
- Aucun code saisi ni secret dans les logs capturés.

## A10. Mise en production

1. Déployer avec `admin.mfa.required = true` : les admins existants gardent l'accès au site et sont dirigés vers
   l'inscription avant tout accès à `/admin/**`.
2. Chaque admin s'inscrit et range ses codes de récupération.
3. Vérifier la procédure de réinitialisation à un seul admin sur l'environnement local avant la production.
