# CONCEPTION — Crédits, abonnements, paiement et factures

Statut : **proposition v3** (à valider avant implémentation) · Périmètre : `backend/` (Java) · Date : 2026-12-28

Document compagnon de **[`CONCEPTION-model-router.md`](CONCEPTION-model-router.md)** (le routeur de modèles) :
les renvois « §4 », « §8 », « §9 »… désignent ce document-là ; la numérotation « 20.x » est conservée ici pour que
les renvois entre les deux documents restent valables. L'inventaire des API client et admin (§21), les tests
(§17), les lots (§18) et les questions ouvertes (§22) sont communs et restent dans le document du routeur.

## 20. Crédits, renouvellement et paiement (prêt pour Stripe ou un autre prestataire)

Cette conception ne branche **aucun** prestataire de paiement : elle prévoit tout ce dont Stripe (ou un autre)
aura besoin, pour que le branchement soit un **adaptateur** et non une refonte. Règle de fond : **le serveur ne
crédite qu'à la réception d'un événement de paiement vérifié**, jamais sur la foi d'un retour du navigateur.

### 20.1 Deux sortes de crédits

| | Crédits **inclus** (offre) | Crédits **achetés / offerts** (portefeuille) |
|---|---|---|
| Origine | l'offre du droit d'accès (abonnement IA ou accès accordé par l'admin, §9.5) | recharge achetée, geste commercial, compensation |
| Durée | la **période** ; perdus à son terme | **lot daté** (12 mois par défaut pour un achat) |
| Renouvellement | automatique à chaque période (§20.2) | non : nouvel achat |
| Stockage | `llm_usage_period.allowance_*` | `llm_credit_lot`, `llm_wallet`, `llm_credit_movement` |

Ordre de consommation : **crédits inclus d'abord**, puis les lots par date d'expiration croissante. Tous les
montants sont **hors taxes**.

### 20.2 Périodes et renouvellement

- Sans abonnement : période = mois calendaire (`source = CALENDAR`), créée paresseusement à la première requête.
- Avec abonnement : période = période de facturation de l'abonnement (`source = SUBSCRIPTION`), ouverte par
  l'événement de **renouvellement payé** (§20.7). Pas d'ouverture sans paiement confirmé.
- À l'ouverture, `allowance_micro_eur` est **figé** depuis l'offre en vigueur (un changement d'offre ne réécrit
  pas une période ouverte, sauf changement d'abonnement : §20.9).
- Pas de report des crédits inclus non consommés (`carry_over` possible plus tard).

### 20.3 Portefeuille et grand livre

- **Lot** (`llm_credit_lot`) : crédits d'une origine, restant, date d'expiration (**12 mois** après l'achat pour une
  recharge), gel éventuel (litige).
- **Grand livre** (`llm_credit_movement`, **en ajout seul**, jamais modifié) : `GRANT`, `CONSUME`, `EXPIRE`,
  `REFUND`, `DISPUTE_LOST`, `ADJUST`. Chaque mouvement est signé, daté, rattaché à un lot, à une requête, à un achat
  ou à un admin.
- **Portefeuille** (`llm_wallet`) : agrégat verrouillé par les réservations (§8.3), pour ne pas sommer les lots à
  chaque requête.
- **Invariants vérifiés chaque nuit** : Σ mouvements = Σ restants des lots = `available` du portefeuille ;
  restant ≥ 0. Écart → e-mail `LLM_ADMIN_LEDGER_MISMATCH`, rien n'est corrigé automatiquement.
- **Expiration** : tâche quotidienne, lots échus → `EXPIRE` du restant ; e-mail `LLM_CREDITS_EXPIRING` 30 jours
  avant.
- Les lots gelés ne sont pas consommables.

### 20.4 Catalogue

- **Recharges** (`llm_credit_pack`) : prix HT, taux de TVA, crédits apportés, validité, offres autorisées,
  **référence du prix chez le prestataire** (`external_price_ref`), actif. Les crédits apportés peuvent dépasser
  le prix (bonus de volume).
- **Offres vendables** (`llm_plan.purchasable`) : prix HT, intervalle (mois / an), référence du prix chez le
  prestataire (§20.9).
- Le catalogue est servi par l'API (`GET /account/llm/packs`, `GET /account/llm/plans`) : le site n'a aucun prix en
  dur.

### 20.5 Achat d'une recharge : cycle de vie

```
CREATED ──checkout ouvert──► PENDING_PAYMENT ──paiement confirmé──► PAID ──remboursement partiel──► PARTIALLY_REFUNDED
   │                              │  │                                │ └──remboursement total──► REFUNDED
   │                              │  └──échec (ex. SEPA refusé)──► FAILED
   │                              └──abandon (24 h)──► EXPIRED       └──litige──► DISPUTED ──gagné──► PAID
   └──(jamais d'état sauté ; un événement qui ferait reculer l'état est ignoré et tracé)    └──perdu──► REFUNDED
```

1. `POST /account/llm/checkout {packId}` : contrôles (rôle `LLM_ROUTER`, recharge autorisée pour l'offre du compte, **profil de facturation complet** — achat
   B2B, la facture doit porter raison sociale, adresse, SIREN, n° de TVA —, pas plus de 5 achats en attente,
   `RateLimiter`), création de `llm_purchase` avec prix, TVA, crédits et **copie du profil de facturation
   figés**, puis demande au prestataire d'une page de paiement → `{purchaseId, checkoutUrl}`.
2. Le navigateur paie chez le prestataire, puis revient sur `/compte/credits?achat=<id>` : la page **interroge**
   `GET /account/llm/purchases/{id}` jusqu'à `PAID` (ou « paiement en cours de confirmation »).
3. Événement `PAYMENT_SUCCEEDED` : vérification **montant et devise = achat**, passage `PAID`, création du lot
   (`GRANT`), **émission de la facture acquittée** (§20.12), e-mail `LLM_CREDITS_ADDED` avec la facture, le tout
   dans **une** transaction. Montant différent → achat laissé en
   attente + `LLM_ADMIN_PAYMENT_ANOMALY`.

Les crédits sont utilisables dès la confirmation : la réservation suivante les voit.

### 20.6 Remboursements et litiges

- **Remboursement** : admin uniquement en V1 (achat entre professionnels : pas de droit de rétractation ; règles
  dans les CGV). `POST /admin/llm/purchases/{id}/refund {amountCents?, reason}` → demande au prestataire ; à la
  **confirmation** (`REFUNDED`), mouvement `REFUND` sur le lot, au plus du **restant** non consommé (au-delà :
  `force: true` explicite, le portefeuille peut alors devenir négatif).
- **Litige** (contestation bancaire) : `DISPUTE_OPENED` → lot **gelé**, achat `DISPUTED`, e-mail admin ;
  `DISPUTE_WON` → dégel ; `DISPUTE_LOST` → `DISPUTE_LOST` du restant et, si les crédits ont déjà été consommés,
  portefeuille négatif : la consommation est bloquée tant qu'il n'est pas positif.
- **Avoirs** : à chaque remboursement confirmé (et à un litige perdu), **avoir** émis automatiquement par
  alex-app.fr (série `AV`), rattaché à la facture d'origine, pour le montant remboursé.

### 20.7 Interface avec le prestataire (port / adaptateur)

**Sortant** — interface `PaymentProvider`, une implémentation par prestataire (`StripeProvider` plus tard,
`FakeProvider` dès la V1) :

| Opération | Usage |
|---|---|
| `upsertCustomer(user, billingProfile)` | crée / met à jour le client chez le prestataire (appelé à chaque modification de `billing_profile`) |
| `createCheckout(purchase)` | page de paiement d'une recharge (clé d'idempotence = `purchase.id`, métadonnées `purchase_id`, `user_id`) |
| `createSubscriptionCheckout(user, plan)` | page de souscription à une offre |
| `createPortalSession(user)` | page du prestataire : moyens de paiement, factures, résiliation |
| `refund(purchase, amountCents)` | remboursement |
| `cancelSubscription(subscription, atPeriodEnd)` | résiliation (admin) |
| `fetchEvent(eventId)` | relecture d'un événement chez le prestataire (rejeu admin) |
| `healthCheck()` | clé valide, point d'événements déclaré et abonné aux bons types (test admin) |

**Entrant** — `POST /payments/webhook/{provider}` (public, hors CSRF, hors session) :
- corps **brut** conservé pour la **vérification de signature** par l'adaptateur (secret du point d'événements,
  tolérance 5 min) ; signature absente ou fausse → `400`, rien n'est écrit ;
- **idempotence** : `payment_event (provider, event_id)` unique — un événement déjà traité est acquitté sans
  effet ;
- l'adaptateur **traduit** en événements normalisés, seuls connus du reste du code :

| Normalisé | Effet |
|---|---|
| `CHECKOUT_COMPLETED` (paiement différé, ex. SEPA) | achat reste `PENDING_PAYMENT` |
| `PAYMENT_SUCCEEDED` | §20.5 étape 3 |
| `PAYMENT_FAILED` | `FAILED`, e-mail `LLM_PAYMENT_FAILED` |
| `CHECKOUT_EXPIRED` | `EXPIRED` |
| `REFUNDED (montant cumulé)` | §20.6 |
| `DISPUTE_OPENED` / `DISPUTE_WON` / `DISPUTE_LOST` | §20.6 |
| `SUBSCRIPTION_ACTIVATED` / `RENEWED (période)` / `PAST_DUE` / `CANCELED` | §20.9 |
| (factures du prestataire) | ignorées : seules les factures d'alex-app.fr font foi (§20.12) |
| `CUSTOMER_UPDATED` | ignoré (la source de vérité du profil est alex-app.fr) |

- **ordre non garanti** : la machine à états ignore un recul et l'enregistre (`IGNORED`) ; un événement pour un
  achat inconnu est conservé (`FAILED`) et signalé ;
- traitement **dans la transaction** de l'enregistrement, réponse `2xx` après validation ; en cas d'erreur `5xx`
  (le prestataire réessaie) ;
- `FakeProvider` : une page locale « Payer / Refuser / Abandonner » qui émet les mêmes événements signés → tout le
  circuit (achat, crédit, remboursement, litige, abonnement) est **testable sans Stripe**, en intégration et en
  local.

**Configuration** (environnement) : `ALEX_PAYMENT_PROVIDER` (`fake` / `stripe` / `disabled`, défaut `disabled`),
`ALEX_PAYMENT_SECRET_KEY` (clé à **droits restreints** : clients, paiements, remboursements, abonnements, rien
d'autre), `ALEX_PAYMENT_WEBHOOK_SECRET`, `ALEX_PAYMENT_MODE` (`test` / `live`, vérifié contre le champ `livemode`
des événements : un événement de test n'est jamais traité en production).

### 20.8 Identité de facturation

- La source est `billing_profile` (existant : raison sociale, adresse, SIREN, SIRET, n° de TVA, normalisés par
  `BillingRules`) ; à chaque modification, `upsertCustomer` (tâche asynchrone via une file, comme l'`Outbox`, pour
  ne pas bloquer la saisie si le prestataire est indisponible).
- Chaque achat **fige** une copie (`billing_snapshot`) : la facture reflète l'identité au moment de l'achat.
- Pas de données de carte chez alex-app.fr (pages hébergées par le prestataire : hors périmètre PCI-DSS au-delà du
  questionnaire le plus simple).

### 20.9 Abonnement payant à une offre (V1)

- Réservé aux rôles `CUSTOMER` et `FREEBIE` ; la souscription crée le droit `SUBSCRIPTION` et donc le rôle
  `LLM_ROUTER` (§9.5). Une offre `purchasable` se souscrit par `POST /account/llm/subscription/checkout {planCode}` → page du
  prestataire.
- **Offre effective** d'un compte : abonnement `ACTIVE` (ou `PAST_DUE` dans sa période de grâce) > accès manuel
  de l'admin ; la surcharge admin (§9.2) s'applique par-dessus.
- `RENEWED` (paiement de l'échéance confirmé) → nouvelle période (§20.2) aux dates du prestataire **et facture
  acquittée** de la période. `PAST_DUE` → grâce 7 jours
  (`grace_until`), e-mail ; au-delà, fin du droit (`LLM_ROUTER` retiré s'il n'y a pas d'autre droit).
  `CANCELED` → fin du droit à la date de fin de période.
- Changement d'offre en cours de période : nouvelle période ouverte immédiatement avec les crédits inclus de la
  nouvelle offre ; la consommation déjà faite est conservée sur l'ancienne (la proration financière est faite par
  le prestataire).
- Gestion (carte, résiliation, factures) : `POST /account/billing/portal` → page du prestataire.

### 20.10 Recharge automatique (prévue, pas en V1)

Table `llm_auto_recharge` (seuil, recharge, maximum par mois). Nécessite un moyen de paiement enregistré et le
paiement « hors session » du prestataire (authentification forte possible → échec + e-mail). Branchement : tâche
déclenchée en Tx 2 quand le portefeuille passe sous le seuil.

### 20.11 E-mails ajoutés

Client : `LLM_CREDITS_ADDED`, `LLM_PAYMENT_FAILED`, `LLM_CREDITS_EXPIRING`, `LLM_REFUND_ISSUED`,
`LLM_SUBSCRIPTION_RENEWED`, `LLM_SUBSCRIPTION_PAST_DUE`, `LLM_SUBSCRIPTION_ENDED`, `LLM_INVOICE_ISSUED` (facture
ou avoir, lien de téléchargement depuis `/compte`, jamais en pièce jointe d'un lien public). Les e-mails de reçu et
de facture du prestataire sont **désactivés**.
Admins : `LLM_ADMIN_PAYMENT_ANOMALY` (montant différent, achat inconnu, événement en échec),
`LLM_ADMIN_DISPUTE`, `LLM_ADMIN_LEDGER_MISMATCH`.

### 20.12 Factures émises par alex-app.fr, comptabilité, obligations

Le prestataire de paiement **encaisse** ; alex-app.fr **facture**. Les documents que le prestataire produit
lui-même (ex. objets « invoice » des abonnements Stripe) ne sont ni envoyés au client ni montrés dans son espace
(envoi désactivé, historique masqué dans le portail) : une seule facture par vente.

**Quand**
- Recharge : facture **acquittée** à la confirmation du paiement (`PAYMENT_SUCCEEDED`), même transaction que le
  crédit.
- Abonnement : facture acquittée à chaque échéance payée (`SUBSCRIPTION_ACTIVATED`, `RENEWED`), avec la période
  facturée.
- Remboursement ou litige perdu : **avoir** sur la facture d'origine.
- Jamais de facture pour un paiement échoué ou en attente.

**Numérotation** : continue, chronologique, **sans trou**, par série et par année (`F2027-000123`,
`AV2027-000004`). Compteur `invoice_sequence` verrouillé (`FOR UPDATE`) dans la transaction qui émet : pas de
séquence PostgreSQL (elle laisse des trous en cas d'annulation).

**Contenu** (mentions obligatoires entre professionnels) : numéro, date d'émission ; **vendeur** (raison sociale,
forme, capital, adresse, SIREN, RCS, n° de TVA — table `billing_seller`, versionnée) ; **acheteur** (raison
sociale, adresse, **SIREN**, n° de TVA — copie figée de `billing_profile`) ; désignation (« Crédits IA — recharge
50 € », « Abonnement Cabinet — janvier 2027 »), quantité, prix unitaire HT, taux et montant de TVA, totaux HT /
TVA / TTC ; date de paiement (acquittée) ; catégorie d'opération (prestation de services) ; option TVA sur les
débits le cas échéant ; pénalités de retard et indemnité forfaitaire de 40 € ; mention de TVA selon le régime
(franchise en base : « TVA non applicable, art. 293 B du CGI » ; acheteur dans un autre État de l'UE avec n° de
TVA : autoliquidation). Le détail par tokens n'apparaît **pas** (le client achète des crédits, pas des tokens).

**Format** : **Factur-X** (PDF/A-3 avec le XML CII embarqué, profil EN 16931), généré **une fois** à l'émission,
stocké en base (`pdf` + empreinte SHA-256, sauvegardé avec la base) ; la facture est **immuable** (trigger : aucune
modification hors statut de transmission, aucune suppression). Bibliothèque envisagée : Mustangproject
(Apache 2.0, Java, s'appuie sur PDFBox) — nouvelle dépendance à valider ; validation du XML en test.

**Facturation électronique** : émission via une **plateforme agréée** obligatoire pour les PME et micro-entreprises
au **1er septembre 2027** (réception obligatoire depuis le 1er septembre 2026), et transmission des données de
paiement (prestations de services). Port `EInvoicingPlatform` (`submit(invoice)`, `status(ref)`, réception des
statuts) sur le modèle de `PaymentProvider`, plateforme et identifiants configurés par l'admin (§20.14) ; d'ici là `einvoice_status = NOT_REQUIRED`. Le format Factur-X et les
données figées rendent la transmission possible sans reprise.

**Comptabilité** : crédits vendus non consommés = produits constatés d'avance ; rapport admin du **passif de
crédits** (vendus, consommés, expirés, remboursés, restants) par mois ; export des factures et avoirs (CSV + PDF)
par période pour l'expert-comptable.

**Conservation** : factures, avoirs, achats et mouvements liés sont des pièces comptables (10 ans) :
`ON DELETE RESTRICT` / `SET NULL` ; à la suppression d'un compte, l'utilisateur est **anonymisé** pour ces lignes
(les factures gardent leur copie figée de l'acheteur, comme la loi l'exige) — procédure à ajouter à la suppression
de compte existante.

**RGPD** : le prestataire de paiement est un sous-traitant (registre, CGV).

### 20.14 Paramètres métier configurés par l'admin

Tout ce qui relève du **métier** se règle en base par l'API admin, sans redéploiement ; seuls les **secrets
d'infrastructure** et les réglages lus au démarrage restent dans l'environnement (`ALEX_LLM_MASTER_KEY`, URL de
base de données, `spring.mvc.async.request-timeout`, délais du serveur).

| Paramètre | Où | API admin | Règles |
|---|---|---|---|
| **Identité de facturation** d'alex-app.fr (raison sociale, forme, capital, adresse, SIREN, SIRET, RCS, n° TVA, régime de TVA, TVA sur les débits, conditions de retard, contact) | `billing_seller`, **versionnée** | `GET /admin/billing/seller` (version en vigueur + historique), `POST /admin/billing/seller` (nouvelle version datée), `POST /admin/billing/seller/preview` (facture d'exemple Factur-X, non numérotée, filigrane « SPÉCIMEN ») | contrôles SIREN / SIRET / TVA par `BillingRules` ; une version utilisée par une facture n'est jamais modifiée ; **aucun achat ni abonnement possible tant qu'aucune identité n'est saisie** (`503 billing_not_configured` sur le checkout) ; régime `FRANCHISE` → TVA 0 et mention art. 293 B, `STANDARD` → taux des recharges / offres |
| **Prix des recharges** | `llm_credit_pack` | `GET`, `POST /admin/llm/packs`, `PATCH /admin/llm/packs/{id}` | un achat en cours garde son prix figé ; le prix chez le prestataire (`external_price_ref`) est vérifié par `POST /admin/llm/packs/{id}/check` (montant et devise identiques) avant activation |
| **Prix des abonnements** et crédits inclus | `llm_plan` | `PATCH /admin/llm/plans/{id}` | un changement de prix d'abonnement crée une **nouvelle** référence de prix chez le prestataire (les prix y sont immuables) ; les abonnés existants gardent l'ancien jusqu'à migration explicite (`POST /admin/llm/plans/{id}/migrate-subscribers {effective: NEXT_PERIOD}`, e-mail d'information préalable) ; crédits inclus : appliqués à la période suivante |
| **Prix d'achat et marges des routes** | `llm_model`, `llm_fx_rate` | §5.4 | non rétroactif (figé dans `llm_usage`) |
| **Plateforme de facturation électronique** | `einvoicing_platform` | `GET`, `POST /admin/billing/einvoicing`, `PATCH /admin/billing/einvoicing/{id}`, `PUT …/{id}/credentials` (écriture seule, chiffrée comme les clés fournisseurs), `POST …/{id}/test` (authentification, annuaire : le SIREN d'alex-app.fr est-il inscrit ?), `POST …/{id}/activate` | une seule plateforme active ; mode `test` / `live` ; sans plateforme active, `einvoice_status = NOT_REQUIRED` et rappel admin à partir du 1er juin 2027 |
| **Limites des offres** (budget, débit, streams, taille, UE, seuils d'alerte) | `llm_plan` | §5.4 | appliquées à la requête suivante (budget : à la période suivante) |
| **Limites d'un compte** | `llm_user_limit` | §5.4 | immédiates |
| **Limites des clés des fournisseurs** (`rpm_limit`, stratégie) | `llm_provider_key`, `llm_provider` | §5.4 | immédiates |
| **Réglages d'exploitation** | `app_setting` | `GET /admin/settings`, `PATCH /admin/settings` | voir ci-dessous |

**`app_setting`** — réglages typés (clé, valeur JSON, type, bornes min / max, valeur par défaut, auteur, date),
relus en mémoire à chaque modification ; la valeur par défaut vient du code, la base ne contient que ce qui a été
changé :

| Clé | Défaut | Bornes |
|---|---|---|
| `llm.failover.max-attempts` | 3 | 1–5 |
| `llm.failover.max-key-attempts` | 2 | 1–5 |
| `llm.quarantine.threshold` / `.initial` / `.max` | 3 / 60 s / 10 min | |
| `llm.provider-key.rejected-quarantine` | 1 h | |
| `llm.max-duration` | 10 min | ≤ `spring.mvc.async.request-timeout` − 1 min (contrôlé) |
| `llm.sse-keepalive` | 15 s | 5–60 s |
| `llm.admin-spend-alert-eur` | 100 | |
| `llm.retention.history` / `.after-last-activity` | 90 j / 180 j | ≥ 30 j |
| `llm.keys.max-active-per-account` | 10 | 1–50 |
| `llm.device-key.ttl` / `.rotation-overlap` | 90 j / 24 h | |
| `credits.purchase.validity-default` | 365 j | |
| `credits.checkout.max-pending` | 5 | |
| `subscription.grace-period` | 7 j | 0–30 j |

Le schéma reçoit donc :

```sql
CREATE TABLE einvoicing_platform (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE,                  -- identifiant de l'adaptateur
    display_name text NOT NULL,
    api_base_url text NOT NULL CHECK (api_base_url ~ '^https://'),
    mode text NOT NULL CHECK (mode IN ('TEST', 'LIVE')),
    credentials_ciphertext bytea,
    credentials_kid text,
    active boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (NOT active OR credentials_ciphertext IS NOT NULL)
);
CREATE UNIQUE INDEX einvoicing_platform_one_active ON einvoicing_platform ((true)) WHERE active;

CREATE TABLE app_setting (
    key text PRIMARY KEY,
    value jsonb NOT NULL,
    updated_by uuid NOT NULL REFERENCES app_user(id),
    updated_at timestamptz NOT NULL DEFAULT now()
);
```

Toutes ces écritures passent par `llm_admin_event` (avant / après, sans secret).

### 20.13 Plugin Obsidian

Aucun paiement dans le plugin : il ouvre `/compte/credits` dans le navigateur (`topup_url` de `/llm/v1/usage`) ;
le message de `429 insufficient_quota` contient ce lien. Le solde (inclus + portefeuille) est lu par `/usage`.

### 20.15 Tables

Partie du brouillon de schéma qui relève de ce document (migrations `V3` pour l'accès, `V5` pour le reste : voir
§14 du document du routeur). `einvoicing_platform` et `app_setting` sont en §20.14.

```sql
-- ===== Crédits achetés et paiement (§20) =====

CREATE TABLE llm_credit_pack (                  -- catalogue des recharges
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE,
    display_name text NOT NULL,
    price_ht_cents integer NOT NULL CHECK (price_ht_cents > 0),
    vat_rate_bp integer NOT NULL DEFAULT 2000,  -- 20 %
    credits_micro_eur bigint NOT NULL CHECK (credits_micro_eur > 0),
    validity_days integer NOT NULL DEFAULT 365 CHECK (validity_days > 0),
    allowed_plans text[] NOT NULL DEFAULT '{}',          -- codes d'offres ; vide = toutes
    external_price_ref text,
    sort_order integer NOT NULL DEFAULT 0,
    active boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE payment_customer (                 -- le compte chez le prestataire
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    external_id text NOT NULL,
    billing_synced_at timestamptz,              -- dernière copie de billing_profile chez le prestataire
    PRIMARY KEY (user_id, provider),
    UNIQUE (provider, external_id)
);

CREATE TABLE llm_purchase (                     -- un achat de recharge
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,   -- pièce comptable : pas de cascade
    pack_id uuid NOT NULL REFERENCES llm_credit_pack(id),
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    status text NOT NULL CHECK (status IN ('CREATED', 'PENDING_PAYMENT', 'PAID', 'FAILED', 'EXPIRED',
                                           'PARTIALLY_REFUNDED', 'REFUNDED', 'DISPUTED')),
    -- figés à la création (le prix du pack peut changer ensuite)
    price_ht_cents integer NOT NULL,
    vat_cents integer NOT NULL,
    total_cents integer NOT NULL,
    currency text NOT NULL DEFAULT 'EUR',
    credits_micro_eur bigint NOT NULL,
    validity_days integer NOT NULL,
    billing_snapshot jsonb NOT NULL,            -- raison sociale, adresse, SIREN, TVA au moment de l'achat
    -- prestataire
    external_checkout_id text UNIQUE,
    external_payment_id text UNIQUE,
    checkout_url_expires_at timestamptz,
    refunded_cents integer NOT NULL DEFAULT 0 CHECK (refunded_cents >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    paid_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (total_cents = price_ht_cents + vat_cents),
    CHECK (refunded_cents <= total_cents)
);
CREATE INDEX llm_purchase_user ON llm_purchase (user_id, created_at DESC);

CREATE TABLE llm_credit_lot (                   -- crédits du portefeuille, par origine
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    source text NOT NULL CHECK (source IN ('PURCHASE', 'ADMIN_GRANT', 'COMPENSATION')),
    purchase_id uuid UNIQUE REFERENCES llm_purchase(id),
    credits_micro_eur bigint NOT NULL CHECK (credits_micro_eur > 0),
    remaining_micro_eur bigint NOT NULL CHECK (remaining_micro_eur >= 0),
    frozen boolean NOT NULL DEFAULT false,      -- litige de paiement en cours
    expires_at timestamptz NOT NULL,
    created_by uuid REFERENCES app_user(id),    -- admin, pour ADMIN_GRANT / COMPENSATION
    reason text,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK ((source = 'PURCHASE') = (purchase_id IS NOT NULL)),
    CHECK (remaining_micro_eur <= credits_micro_eur)
);
CREATE INDEX llm_credit_lot_spendable ON llm_credit_lot (user_id, expires_at) WHERE remaining_micro_eur > 0;

CREATE TABLE llm_wallet (                       -- agrégat verrouillable des lots (cohérence vérifiée chaque nuit)
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    available_micro_eur bigint NOT NULL DEFAULT 0,   -- peut devenir négatif après un litige perdu
    reserved_micro_eur bigint NOT NULL DEFAULT 0 CHECK (reserved_micro_eur >= 0),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE llm_credit_movement (              -- grand livre, en ajout seul
    id bigserial PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    lot_id uuid REFERENCES llm_credit_lot(id),
    kind text NOT NULL CHECK (kind IN ('GRANT', 'CONSUME', 'EXPIRE', 'REFUND', 'DISPUTE_LOST', 'ADJUST')),
    amount_micro_eur bigint NOT NULL,           -- signé : + crédit, − débit
    usage_id uuid,                              -- CONSUME : la requête (pas de FK : le journal est purgé, §13)
    purchase_id uuid REFERENCES llm_purchase(id),
    actor_id uuid REFERENCES app_user(id),      -- admin, pour ADJUST / GRANT manuels
    reason text,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX llm_credit_movement_user ON llm_credit_movement (user_id, created_at DESC);

CREATE TABLE llm_subscription (                 -- abonnement payant à une offre (§20.9)
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
    plan_id uuid NOT NULL REFERENCES llm_plan(id),
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    external_id text NOT NULL UNIQUE,
    status text NOT NULL CHECK (status IN ('INCOMPLETE', 'ACTIVE', 'PAST_DUE', 'CANCELED')),
    current_period_start timestamptz,
    current_period_end timestamptz,
    cancel_at_period_end boolean NOT NULL DEFAULT false,
    grace_until timestamptz,                    -- PAST_DUE : offre conservée jusqu'à cette date
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX llm_subscription_one_live ON llm_subscription (user_id) WHERE status <> 'CANCELED';

CREATE TABLE billing_seller (                   -- identité d'alex-app.fr sur les factures, versionnée
    id serial PRIMARY KEY,
    valid_from timestamptz NOT NULL UNIQUE,
    legal_name text NOT NULL,                   -- raison sociale
    legal_form text NOT NULL,                   -- forme juridique (SAS, EURL, EI…)
    share_capital text,                         -- capital social (sociétés)
    address text NOT NULL,
    siren text NOT NULL CHECK (siren ~ '^[0-9]{9}$'),
    siret text CHECK (siret IS NULL OR siret ~ '^[0-9]{14}$'),
    rcs text,                                   -- « RCS Paris 123 456 789 »
    vat_number text,
    vat_regime text NOT NULL CHECK (vat_regime IN ('STANDARD', 'FRANCHISE')),   -- FRANCHISE : art. 293 B du CGI
    vat_on_debits boolean NOT NULL DEFAULT false,   -- option pour le paiement de la TVA d'après les débits
    late_payment_terms text NOT NULL,           -- pénalités de retard + indemnité forfaitaire de 40 €
    contact_email text NOT NULL
);

ALTER TABLE llm_access_grant ADD FOREIGN KEY (subscription_id) REFERENCES llm_subscription(id);

CREATE TABLE invoice_sequence (                 -- numérotation continue, sans trou, par série et par année
    series text NOT NULL CHECK (series IN ('F', 'AV')),     -- F = facture, AV = avoir
    year integer NOT NULL,
    last_number integer NOT NULL DEFAULT 0,
    PRIMARY KEY (series, year)
);

CREATE TABLE llm_invoice (                      -- factures et avoirs émis par alex-app.fr (immuables)
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    number text NOT NULL UNIQUE,                -- F2027-000123 / AV2027-000004
    kind text NOT NULL CHECK (kind IN ('INVOICE', 'CREDIT_NOTE')),
    user_id uuid REFERENCES app_user(id) ON DELETE SET NULL,   -- l'identité est dans buyer_snapshot
    purchase_id uuid REFERENCES llm_purchase(id),
    subscription_id uuid REFERENCES llm_subscription(id),
    corrects_invoice_id uuid REFERENCES llm_invoice(id),      -- avoir : la facture corrigée
    seller_id integer NOT NULL REFERENCES billing_seller(id),
    buyer_snapshot jsonb NOT NULL,              -- raison sociale, adresse, SIREN, n° TVA figés
    lines jsonb NOT NULL,                       -- désignation, quantité, PU HT, taux TVA, montants
    operation_category text NOT NULL DEFAULT 'SERVICES',      -- mention obligatoire (réforme)
    total_ht_cents integer NOT NULL,
    total_vat_cents integer NOT NULL,
    total_ttc_cents integer NOT NULL,
    vat_mention text,                           -- « TVA non applicable, art. 293 B du CGI », autoliquidation…
    issued_at timestamptz NOT NULL,
    paid_at timestamptz,                        -- facture acquittée (paiement reçu avant émission)
    period_start timestamptz,                   -- abonnement : période facturée
    period_end timestamptz,
    pdf bytea NOT NULL,                         -- Factur-X (PDF/A-3 + XML CII), généré une fois
    pdf_sha256 bytea NOT NULL CHECK (octet_length(pdf_sha256) = 32),
    einvoice_status text NOT NULL DEFAULT 'NOT_REQUIRED'
        CHECK (einvoice_status IN ('NOT_REQUIRED', 'PENDING', 'SENT', 'ACCEPTED', 'REJECTED')),
    einvoice_ref text,                          -- identifiant chez la plateforme agréée
    CHECK (total_ttc_cents = total_ht_cents + total_vat_cents),
    CHECK ((kind = 'CREDIT_NOTE') = (corrects_invoice_id IS NOT NULL)),
    CHECK (num_nonnulls(purchase_id, subscription_id) = 1)
);
-- immuable : aucune mise à jour hors statut de transmission, aucune suppression (trigger)

CREATE TABLE payment_event (                    -- événements reçus du prestataire : idempotence et rejeu
    provider text NOT NULL,
    event_id text NOT NULL,
    type text NOT NULL,                         -- type du prestataire (checkout.session.completed…)
    normalized text,                            -- PAYMENT_SUCCEEDED, REFUNDED… (§20.7)
    received_at timestamptz NOT NULL DEFAULT now(),
    processed_at timestamptz,
    status text NOT NULL CHECK (status IN ('RECEIVED', 'PROCESSED', 'IGNORED', 'FAILED')),
    error text,
    payload jsonb NOT NULL,                     -- objet de l'événement (aucun numéro de carte : le prestataire ne les envoie pas)
    PRIMARY KEY (provider, event_id)
);

CREATE TABLE llm_auto_recharge (                -- prévu, pas en V1 (§20.10)
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    enabled boolean NOT NULL DEFAULT false,
    threshold_micro_eur bigint NOT NULL,
    pack_id uuid NOT NULL REFERENCES llm_credit_pack(id),
    max_per_month integer NOT NULL DEFAULT 2,
    updated_at timestamptz NOT NULL DEFAULT now()
);
```
