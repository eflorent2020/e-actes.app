# IMPLÉMENTATION — Routeur de modèles, facturation du compte, crédits IA

Prompt à donner à un agent de code (Claude Code ou autre), **une phase par session**. Il découpe la conception
en phases livrables, chacune une PR vers `develop`, testée et autonome.

Conception de référence (à lire, elle fait foi en cas de doute) :
- [`CONCEPTION-model-router.md`](CONCEPTION-model-router.md) — le routeur et les crédits IA (« §1 » à « §22 ») ;
- [`CONCEPTION-facturation.md`](CONCEPTION-facturation.md) — la facturation du compte (« §F1 » à « §F19 ») ;
- [`CONCEPTION-admin-otp.md`](CONCEPTION-admin-otp.md) — la double authentification des admins (« §A1 » à « §A10 »).

**Utilisation** : ouvrir une session dans `e-actes.app`, coller la section « Règles communes » puis la section de
la phase, par exemple : « Exécute la phase 3 de `backend/IMPLEMENTATION-model-router.md` ». Ne jamais enchaîner
deux phases dans la même PR.

---

## Règles communes (à respecter dans chaque phase)

**Avant d'écrire du code**
1. Lire `AGENT.md`, `CONTRIBUTING.md`, `backend/README.md`, `DESIGN.md`, puis les sections de conception citées par
   la phase. Lire le code existant voisin avant d'en écrire (style, nommage, Javadoc en anglais, messages
   d'erreur, tests).
2. Partir de `develop` à jour : `git switch develop && git pull && git switch -c feat/llm-phase-<n>-<sujet>`.
3. Lancer `./mvnw verify` (dans `backend/`, Docker nécessaire pour Testcontainers) : l'état de départ doit être
   vert. Sinon, s'arrêter et le signaler.

**Conventions du dépôt** (déjà en place, à suivre)
- Java 25, Spring Boot 4.2, Spring MVC + threads virtuels, **`JdbcClient`** (pas de JPA), Flyway.
- **Migrations** : une par phase, `V<n>__<sujet>.sql` dans `src/main/resources/db/migration` ; ne **jamais**
  modifier une migration déjà appliquée (`V1`, ni celles des phases précédentes une fois mergées).
- Erreurs : RFC 9457 via `ApiException` partout, **sauf** `/llm/v1/**` (format OpenAI, §4.5).
- Contrat : `src/main/resources/static/openapi.yaml` écrit à la main, vérifié par `SpecContractTests` — chaque
  route ajoutée y figure dans la même PR.
- Configuration d'environnement dans `application.yml` (`alex.*`) seulement pour les secrets et réglages lus au
  démarrage ; tout réglage métier va en base (`app_setting`, §F13).
- E-mails : `Outbox` + `MailTemplates` (fr / en).
- Limitation : `RateLimiter` existant.
- **Tests** : règle d'`AGENT.md` — tester toute fonction de complexité cognitive > 5 (mesurée avec
  `./bin/cccc backend/src/main/java --format table`) ou contenant une expression régulière ; tests d'intégration
  avec `IntegrationTest` (Testcontainers Postgres) et `MutableClock` pour le temps.

**Invariants à ne jamais casser**
- Aucun prompt, aucune réponse, aucun appel d'outil n'est stocké ni journalisé (§13). L'en-tête `Authorization`
  n'est jamais journalisé.
- Aucune réponse client ne contient prix d'achat, marge, taux de change, identifiant de clé fournisseur ou
  identifiant de requête chez le fournisseur (§4.2).
- Aucun secret relisible par l'API (clés fournisseurs, identifiants de plateforme) : écriture seule, chiffré.
- Aucune connexion de base de données tenue pendant un appel au fournisseur (pool de 5, partagé avec mcp).
- Le serveur ne crédite et ne facture qu'à la réception d'un événement de paiement **vérifié** (§F1).
- Historique jamais modifié (consommation, grand livre, commandes, factures) : on corrige par une nouvelle ligne.
- `billing` n'importe aucune classe de `llm` ; `llm` n'importe aucune classe d'un prestataire de paiement.

**Fin de phase**
1. `./mvnw verify` vert ; `./bin/cccc` relu pour les nouvelles fonctions.
2. `openapi.yaml` à jour ; `DESIGN.md` (carte des modules) et `DEPLOY.md` si la phase les touche.
3. Mettre à jour la case de la phase dans « Suivi » en bas de ce fichier.
4. Commit(s) clairs, push, `gh pr create --base develop` avec : résumé, sections de conception couvertes,
   écarts éventuels par rapport à la conception (et pourquoi), comment tester.
5. **Écart de conception** : si une règle de la conception est impossible ou nettement améliorable, ne pas
   improviser en silence — l'écrire dans la PR et proposer la modification du document de conception dans la
   même PR.

**S'arrêter et demander** si : la base de départ est rouge ; une décision de conception manque (voir §22) ; une
dépendance nouvelle non listée ici paraît nécessaire ; une modification touche du code hors du périmètre de la
phase au-delà de la liste « code existant ».

---

## Phase 0 — Lecture et vérifications (sans PR)

But : réduire les surprises avant la phase 1.

- Lire les deux documents de conception en entier.
- Vérifier dans le code les points d'accroche cités par la conception et noter tout écart :
  `SecurityConfig` (chaînes, exemptions CSRF), `AdminService.setRoles` (`revokeAllForUser` au retrait d'un rôle),
  `GrantRepository.Revoked`, `OAuthService` (ressources, rôles), `application.yml` (`alex.oauth.resources`),
  `RetentionJob`, `Outbox.Template`, `BillingRules`, `PasswordService`, `TimeConfig` ; et le comportement de la
  sauvegarde quand le quota passe à 0 ou que l'appareil est révoqué (BACKUP-SPEC.md, `BackupRevocation`,
  `BackupAdminController` : quota par compte), pour le fulfillment `BACKUP_QUOTA` (§F3, §F19).
- Vérifier les dépendances envisagées et leur licence : `jtokkit` (compteur de tokens, §7.1), Mustangproject
  (Factur-X, §F10).
- Livrable : un court rapport (dans la conversation) des écarts trouvés ; aucune modification.

## Phase A — Double authentification des administrateurs (préalable, migration propre)

Conception : [`CONCEPTION-admin-otp.md`](CONCEPTION-admin-otp.md) en entier. À livrer **avant la phase 1** : elle
protège aussi l'administration existante (rôles, quotas de sauvegarde) et fournit la re-vérification ⚿ utilisée
par toutes les phases suivantes. Indépendante du routeur.

À faire
- Migration `V2__admin_otp.sql` (§A7) : `user_otp`, `user_otp_recovery_code`, colonnes `mfa_verified_at` et
  `mfa_step_up_at` de `user_session` (les migrations du routeur commencent à `V3`).
- `security/otp` : `Totp`, `Base32` (sans dépendance), `OtpSecretBox` (`ALEX_OTP_MASTER_KEY`), `OtpService`
  (inscription, confirmation, vérification, re-vérification, anti-rejeu, verrouillage, codes de récupération),
  `OtpController` (`/auth/otp/*`), `OtpAdminController` (`/admin/users/{id}/otp`), `AdminMfaFilter`,
  annotation `@SensitiveAdminAction` + intercepteur.
- `AuthController.login` : session **en attente** pour un admin avec facteur, réponse `{mfaRequired}` ;
  `SessionAuthenticationFilter` : accès restreint d'une session en attente, renouvellement de l'identifiant à la
  vérification.
- Réglages `admin.mfa.*` dans `application.yml` (`app_setting` n'existe pas encore : la phase 1 les y déplacera).
- E-mails `ADMIN_OTP_ENABLED`, `ADMIN_OTP_RECOVERY_USED`, `ADMIN_OTP_FAILURES`, `ADMIN_OTP_RESET`,
  `ADMIN_SENSITIVE_ACTION`.
- Actions ⚿ existantes : `PUT /admin/users/{id}/roles`, `PUT /admin/users/{id}/backup-quota` et la
  réinitialisation du facteur d'un autre admin.
- Aide de test : inscrire et vérifier le facteur d'un admin de test ; tous les tests admin existants l'utilisent.
- `openapi.yaml` (tag « Admin security », nouveaux codes d'erreur), `DEPLOY.md` (`ALEX_OTP_MASTER_KEY`,
  procédure de réinitialisation à un seul admin).

Critères d'acceptation
- Un compte non admin ne voit aucun changement (test de non-régression).
- Un admin sans facteur n'accède à aucune route `/admin/**` (`403 MFA_ENROLLMENT_REQUIRED`) mais garde son espace
  client.
- Un admin vérifié accède à `/admin/**` ; après 12 h, `401 MFA_REQUIRED` ; une action ⚿ sans re-vérification de
  moins de 5 min → `403 STEP_UP_REQUIRED`.
- Vecteurs RFC 6238 et RFC 4648 passent ; un code ne sert qu'une fois ; 5 échecs verrouillent 15 min.

Tests : §A9 en entier.

## Phase 1 — Socle de configuration du routeur (lot 1, `V3`)

Conception : §5.1 à §5.4 (sauf tests de route), §5.6 (stockage des clés), §8.1 (`Pricing`), §20.8, §F13
(`app_setting`), §5.4 « Actions sensibles », §14 (`V3`).

À faire
- `V3__llm_config.sql` : `llm_provider`, `llm_provider_key`, `llm_model`, `llm_fx_rate`, `llm_plan`, `admin_event`,
  `app_setting`.
- `llm/config` : repositories, `SecretBox` (AES-256-GCM, `ALEX_LLM_MASTER_KEY`, `kid`, AAD = id de la clé),
  `UpstreamUrlGuard` (https, refus des IP privées / loopback / link-local après résolution DNS).
- `llm/pricing/Pricing` : coût d'achat, marge, facteur d'offre, plancher, change ; `BigDecimal`, un seul arrondi
  `CEILING` ; refus `margin × facteur < 1`.
- `common/settings/AppSettings` : réglages typés, défauts dans le code, bornes, cache rechargé à l'écriture ;
  `GET` / `PATCH /admin/settings`.
- Actions sensibles : annoter `@SensitiveAdminAction` (re-vérification TOTP de la phase A) ; `admin_event` pour
  toute écriture ; déplacer les réglages `admin.mfa.*` dans `app_setting`.
- API admin : fournisseurs, clés des fournisseurs (écriture seule), routes (dont `priorities`, `default`,
  `margin`, `price-preview`), offres IA, taux de change ; `POST /admin/llm/providers/{id}/test` et
  `…/keys/{keyId}/test` (`GET /models` chez le fournisseur).
- Démarrage refusé si des clés actives existent sans clé maître.

Hors périmètre : tout appel de complétion, toute route client.

Critères d'acceptation
- Une clé de fournisseur posée n'est relisible par aucune route ni présente dans `admin_event`.
- `PUT /admin/llm/models/priorities` réordonne tout en une transaction (contrainte différée).
- Les actions ⚿ de la phase sont refusées sans re-vérification TOTP récente (`403 STEP_UP_REQUIRED`).

Tests : `Pricing` (recouvrements, change, marge, facteur, plancher, arrondi), `SecretBox` (AAD, rotation),
`UpstreamUrlGuard` (regex, IP privées), `AppSettings` (bornes), sécurité admin (401 / 403 / CSRF), validations
(400 / 409), audit, test de fournisseur contre un faux serveur HTTP local.

## Phase 2 — Droits, rôle `LLM_ROUTER` et clés API (lot 2, `V4`)

Conception : §F2 (catalogue, sans paiement), §F3 (interface `Fulfillment`), §F4, §9.4, §9.5, §19.3, §19.5, §14 (`V4`),
§F16 (`V4`).

À faire
- `V4__entitlements_keys.sql` : `billing_product` (`tier`, `grants_roles` en liste), `billing_price` (`trial_days`,
  `trial_requires_payment_method`), `managed_role` (`LLM_ROUTER` → `KEEP_DEVICES`, `CUSTOMER` → `REVOKE_DEVICES`),
  `entitlement`, contrainte des rôles connus ; **reprise** : produit `cabinet-historique` et un droit `ADMIN`
  « historique » pour chaque `CUSTOMER` existant (§F4) ; `llm_api_key` ; contrainte `oauth_grant_resources`
  étendue.
- `billing/catalog` : produits et prix, API admin (création, modification ⚿, prix ⚿), catalogue public
  `GET /billing/catalog` (sans session) et `GET /account/billing/products` (tous les produits vendables avec
  `eligible` et la raison).
- `billing/fulfillment` : interface `Fulfillment`, `FulfillmentRegistry` (beans découverts par `code()`),
  validation de `config` à l'enregistrement d'un produit.
- `billing/entitlement` : `RoleSync` (seul code qui pose / retire un rôle géré ; `on_removal`), `RoleFulfillment`
  (`ROLE`), accès manuel `POST` / `DELETE /admin/users/{id}/entitlements` ⚿, tâche quotidienne des `valid_until`,
  `GET /account/billing/entitlements`.
- `AdminService.setRoles` refuse les rôles gérés (`LLM_ROUTER`, `CUSTOMER`) ; le retrait de `LLM_ROUTER` ne
  déconnecte aucun appareil, celui de `CUSTOMER` garde le comportement actuel ; un produit à plusieurs rôles crée
  un droit par rôle.
- `llm/auth` : format `alx_…` + CRC32, SHA-256, `LlmKeyFilter` (cache 30 s), chaîne Spring Security dédiée
  `/llm/v1/**` (sans session ni CSRF), refus d'une clé en paramètre d'URL ; clés personnelles
  (`/account/llm/keys`, affichées une seule fois, sous-budget, routes permises, e-mail `LLM_KEY_CREATED`) ;
  clés d'appareil (`/desktop/llm/v1/key`, rotation avec recouvrement 24 h, révocation via
  `GrantRepository.Revoked`) ; ressource OAuth `https://api.alex-app.fr/llm` (scope `llm:keys`, rôle `LLM_ROUTER`,
  client `alex-desktop` seulement) ; `GET /desktop/llm/v1/config`.
- Produit non vendable `ia-offert` et offre IA `offert` (données de migration) ; action combinée
  `POST` / `PATCH` / `DELETE /admin/users/{id}/llm-offer` ⚿ et `GET /admin/llm/offers` (§9.6) : droit `ADMIN` +
  surcharge de budget (la table `llm_user_limit` arrive en phase 4 : jusque-là l'action pose le droit et refuse un
  budget explicite) ; e-mail `LLM_OFFER_GRANTED`. Les crédits offerts (`giftCreditsMicroEur`) sont acceptés à
  partir de la phase 6.
- Fulfillment `LLM_ALLOWANCE` : **squelette** seulement (`validateConfig` vérifie `config.llm_plan` ; les périodes
  viennent en phase 6).

Critères d'acceptation
- Un compte sans droit : `/llm/v1/**` et `/desktop/llm/v1/*` → `403 llm_access_required`.
- Accès manuel → rôle posé ; fin du droit → rôle retiré **sans** déconnexion des appareils (OCR et sauvegarde
  continuent : test explicite).
- `PUT /admin/users/{id}/roles` avec `LLM_ROUTER` ou `CUSTOMER` → 400.
- Après la migration, chaque compte `CUSTOMER` existant garde son rôle et ses appareils.
- `alex-assistant` ne peut pas obtenir la ressource `llm`.

Tests : §17 « Clés », « Rôle `LLM_ROUTER` », §F18 « Catalogue », « Droits ».

## Phase 3 — Routeur (lot 3, sans migration)

Conception : §4, §5.5, §5.6 (choix et bascule de clé), §6, §7.1 (estimation), §11.1, §11.4, §12, §17 « Relais »,
« Compatibilité », « Information du client ».

À faire
- `llm/proxy` : `ModelsController` (prix du compte, défaut, extensions `alex_*` autorisées seulement),
  `ChatCompletionsController`, `RequestSanitizer` (liste blanche, plafonds, `reasoning_effort`, `n`, `user`
  pseudonymisé, `extra_params` en dernier, `model: "auto"`), `UpstreamClient` (`java.net.http`, délais),
  `SseRelay` (relais octet pour octet, keep-alive, lecture d'`usage`, retrait du chunk d'`usage` non demandé,
  annulation amont si le client part), `OpenAiErrors` (format OpenAI, `x-should-retry`).
- `llm/routing` : `RoutePlanner` (candidats, exclusions, quarantaine en fin de liste), `FailoverExecutor` (clé
  suivante puis route suivante, avant le premier octet seulement), `RouteHealth` (quarantaines routes et clés,
  en mémoire), stratégies `PRIORITY` / `STICKY` / `ROUND_ROBIN`, `rpm_limit`.
- `supports_stream_usage` mesuré ; estimation par `jtokkit` (+10 %), repli octets / 3.
- `spring.mvc.async.request-timeout: 11m` ; arrêt gracieux (§11.4).
- Admin : `models/{id}/test`, `test-all`, `routing/simulate`, `health`, remises en service.
- Comptage **provisoire** : en attendant la phase 4, une requête n'est ni réservée ni débitée, mais
  `/llm/v1/**` reste fermé en production tant que la phase 4 n'est pas livrée (drapeau
  `alex.llm.enabled=false` par défaut).
- Tests de compatibilité : SDK OpenAI Python et Node, OpenCode non interactif (`scripts/`), lancés en CI contre
  un faux fournisseur.

Critères d'acceptation : §5.5 (tableau des déclencheurs de bascule) entièrement couvert par des tests ; un
fournisseur silencieux 40 s → keep-alive reçus et réponse complète ; aucun champ interdit dans une réponse
client.

## Phase 4 — Comptage, plafonds et alertes (lot 4, `V5`)

Conception : §7.2, §8.2, §8.3 (crédits inclus seulement), §8.4, §9.1 à §9.3, §10, §13 (rétention du journal),
§20.2 (périodes calendaires).

À faire
- `V5__llm_metering.sql` : `llm_usage`, `llm_usage_period`, `llm_key_usage_period`, `llm_user_limit`, `llm_alert`,
  `llm_ops_alert`.
- `llm/metering/Reservations` : Tx 1 / Tx 2 courtes, verrou de la période, réservation au prix du candidat le
  plus cher, sous-budget de clé ; interface prête à recevoir le portefeuille (phase 6).
- `PendingSweeper` ; `ConcurrencyGate` (streams simultanés) ; débit par compte (`RateLimiter`).
- `/llm/v1/usage`, `/account/llm/usage`, `usage.csv`, `requests` ; `PUT /account/llm/alerts`.
- Alertes utilisateur (seuils, unicité par période) et admins (dépense, route ou clé en quarantaine, aucune
  route, clé de fournisseur refusée) ; `alerts/test`.
- `RetentionJob` : purge du journal (3 mois glissants pour un compte actif, figé puis supprimé 6 mois après la
  dernière activité, `PENDING` épargnées).
- Supervision admin : usage agrégé, CSV, `dashboard` (coût, facturé, marge), consommation d'un compte.
- Activer `alex.llm.enabled` par défaut à la fin de cette phase.

Critères d'acceptation : deux requêtes parallèles au bord du budget → une seule passe ; déconnexion en plein
stream → `ESTIMATED` ; `PENDING` balayé ; purge conforme aux trois cas de §13.

## Phase 5 — Facturation du compte, sans prestataire réel (lot 5, `V6`)

Conception : §F1, §F5 à §F15, §F16 (`V6`), §F17, §F18.

À faire
- `V6__billing.sql`.
- `billing/payments` : port `PaymentProvider`, `FakeProvider` (page locale Payer / Refuser / Abandonner, commandes
  de test : renouveler, impayé, litige, événements **signés**), `PaymentWebhookController`
  (`/payments/webhook/{provider}` public, hors CSRF, corps brut), `PaymentEventProcessor` (normalisation,
  idempotence, machine à états, désordre, `livemode`), `CustomerSync` (file).
- `billing/checkout` (commandes), `billing/subscription` (une vivante par famille, grâce, résiliation, portail) ;
  appels aux fulfillments dans la transaction de l'événement.
- **Essai** (§F6.1) : `TRIALING`, `onTrialStarted`, un essai par SIREN et par famille (`trial_usage`), profil de
  facturation exigé, pas de facture, rappel J − 7 (`TrialReminderJob`), conversion automatique, résiliation
  pendant l'essai ; le `FakeProvider` simule l'enregistrement de la carte et la conversion.
- Fulfillment `BACKUP_QUOTA` (module `backup`, 10 Go par offre) et ouverture de la ressource de sauvegarde au rôle
  `CUSTOMER` (`application.yml`) : l'offre 2 comprend OCR, MCP et sauvegarde ; **conservation 30 jours** après la
  fin de l'abonnement (`backup_retention`, rappels, annulation au réabonnement, effacement par
  `BackupPurge.purgeAccountBackups` qui garde le compte) (§F19).
- **Niveaux** (§F6.2) : montée immédiate au prorata (facture de régularisation contrôlée), descente programmée
  en fin de période, annulation ; `onSubscriptionChanged` sur l'union des fulfillments.
- **Récurrent** (§F6.3) : `PAYMENT_ACTION_REQUIRED`, `PAYMENT_PROCESSING` (SEPA), relances pendant la grâce ;
  le `FakeProvider` sait les émettre.
- `billing/invoicing` : `billing_seller` versionné (spécimen), numérotation sans trou, factures et avoirs
  Factur-X immuables (trigger), PDF au seul titulaire ; `billing/einvoicing` : configuration de la plateforme
  (port seulement, pas de transmission).
- Remboursements et litiges (admin ⚿), rejeu d'événement, export comptable, tableau de bord de la facturation.
- Suppression de compte : résilier, anonymiser les lignes comptables.
- E-mails `BILLING_*`.

Critères d'acceptation : les quatre offres de la page de vente fonctionnent de bout en bout avec `FakeProvider`
(essai sur l'offre 2 et sur l'offre 3 avec conversion automatique, montée et descente de niveau, recharge
réservée à l'offre avec IA) ; commande → facture ; abonnement → droits → facture de période ; retour navigateur sans événement → rien ; signature fausse → 400 sans écriture ; une exception
dans un fulfillment annule tout et marque l'événement `FAILED`.

Tests : §F18 en entier.

## Phase 6 — Crédits IA (lot 6, `V7`)

Conception : §20 en entier, §8.3 (portefeuille), §10.1 (alertes avec portefeuille).

À faire
- `V7__llm_credits.sql`.
- `llm/credits` : `Wallet`, `CreditLedger` (invariants nocturnes), `CreditExpiryJob`, `PeriodService`
  (périodes ouvertes par l'abonnement), `LlmAllowanceFulfillment` complet, `LlmCreditsFulfillment`
  (lot, remboursement, litige, contrôle au checkout), `LlmDeferredRevenue`.
- `LlmAllowanceFulfillment` : période d'essai avec `config.trial_llm_plan`, ouverture à la montée, clôture à la
  descente.
- `Reservations` étendu au portefeuille (verrou période puis portefeuille, consommation inclus puis lots par
  expiration, portefeuille négatif bloquant).
- Gestes et ajustements admin ⚿ ; `GET /account/llm/wallet` ; `GET /admin/llm/credits/liability`, `…/check`.
- E-mails `LLM_CREDITS_ADDED`, `LLM_CREDITS_EXPIRING`, `LLM_WALLET_LOW`, `LLM_ALLOWANCE_USED`, `LLM_ACCESS_ENDED`.

Critères d'acceptation : §17 « Crédits IA » couvert ; abonnement IA payé (FakeProvider) → rôle, période, crédits
inclus utilisables ; recharge payée → lot utilisable à la requête suivante.

## Phase 7 — Exploitation (lot 7)

Conception : §11.2 à §11.4, §13, §16.

À faire : `deploy/caddy/www.caddy` (exclusion de `encode`, `flush_interval -1`, `stream_close_delay`, délais,
`max_size`, pour `www` et `api`), `frontend/Caddyfile` (même chose en local), `docker-compose.prod.yml`
(`stop_grace_period`), `DEPLOY.md` (Caddy, nginx de référence, variables `ALEX_LLM_*` et `ALEX_PAYMENT_*`,
procédure de rotation des clés), `openapi.yaml` relu en entier.

Critères d'acceptation : `caddy validate` passe sur le fichier modifié ; un stream de 6 minutes traverse la pile
locale (`docker compose`) sans coupure ; un `caddy reload` pendant un stream ne le coupe pas.

## Phase 8 — Adaptateur Stripe (lot 8)

Conception : §F8, §F1 (factures Stripe désactivées), §F12 (RGPD).

À faire : `billing/payments/stripe/StripeProvider` (HTTP de la JDK ou SDK officiel — à trancher dans la PR, version
d'API Stripe épinglée), vérification de signature, traduction des événements vers les événements normalisés,
`checkPrice` (HT, TVA ajoutée, essai), `healthCheck`, portail client (historique des factures Stripe masqué), envoi
des factures et reçus Stripe désactivé ; **essai avec carte demandée** (Checkout en mode abonnement,
`trial_period_days`, collecte du moyen de paiement obligatoire, fin d'essai sans moyen de paiement → annulation) ;
**montée** (prorata facturé immédiatement) et **descente programmée** (planification de changement en fin de
période) ; **authentification forte** (lien de paiement hébergé de l'échéance) ; **SEPA** (paiement en cours puis
confirmé ou rejeté) ; documentation de la configuration du compte Stripe (produits, prix, point d'événements et types
d'événements, clé restreinte) dans `DEPLOY.md`.

Critères d'acceptation : les tests d'intégration de la phase 5 repassent avec l'adaptateur Stripe en **mode test**
(Stripe CLI pour relayer les événements) ; aucun traitement d'un événement `livemode` différent du mode configuré.

## TODO

- **Phase 8 — validation en mode test Stripe** (critère d'acceptation non encore vérifié) : clé restreinte
  `rk_test_…` et Stripe CLI (`stripe listen --forward-to …/payments/webhook/stripe`, événements dans la version par défaut du compte, `2026-12-16.endive`),
  puis les parcours de `DEPLOY.md` (section Stripe, « Test mode end to end ») : cartes de test, SEPA, 3-D Secure,
  Test clocks (fin d'essai, renouvellement), litiges. D'ici là, `ALEX_PAYMENT_PROVIDER=disabled` en production.

## Phases suivantes (hors V1)

- **9** — Transmission à une plateforme agréée de facturation électronique (avant le 1er septembre 2027) :
  adaptateur `EInvoicingPlatform`, statuts, relances.
- **10** — Recharge automatique, adaptateur Anthropic, jetons OAuth `llm`, tarifs par paliers de contexte.
- Story **page de vente** (frontend, après la phase 5 ; encaissement réel après la phase 8) : §F15, §F19.
- Stories **frontend** : écrans de §21.3 et §F15.
- Story **plugin Obsidian** (après la phase 3) : §19.4, §19.6.

---

## Suivi

| Phase | État | PR |
|---|---|---|
| 0 — Lecture et vérifications | fait (rapport dans la conversation, sans PR) | — |
| A — Double authentification des admins | fait | #123 |
| 1 — Socle de configuration | fait | #124 |
| 2 — Droits, `LLM_ROUTER`, clés API | fait | #125 |
| 3 — Routeur | fait | #126 |
| 4 — Comptage, plafonds, alertes | fait | #127 |
| 5 — Facturation du compte | fait | #128 |
| 6 — Crédits IA | fait | #129 |
| 7 — Exploitation | fait ; stream de 6 min vérifié sur la pile `docker compose` complète | #130 |
| 8 — Adaptateur Stripe | code livré (#131) ; **TODO** : validation en mode test Stripe | #131 |
