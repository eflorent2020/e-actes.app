# CONCEPTION — Facturation du compte (catalogue, abonnements, paiement, factures)

Statut : **proposition v4** (à valider avant implémentation) · Périmètre : `backend/` (Java) · Date : 2026-12-28

La facturation est un module **du compte utilisateur**, indépendant de ce qui est vendu. Il vend des
**produits**, encaisse par un **prestataire de paiement** (Stripe ou autre), **émet les factures** d'alex-app.fr et
accorde des **droits** (rôles). Il ne sait rien des tokens ni des modèles.

Ses premiers clients :

| Produit | Story | Effet une fois payé |
|---|---|---|
| **Abonnement IA** (offres « Essentiel », « Cabinet »…) | routeur de modèles ([`CONCEPTION-model-router.md`](CONCEPTION-model-router.md)) | rôle `LLM_ROUTER` + crédits IA inclus par période |
| **Recharge de crédits IA** | routeur de modèles | lot de crédits IA valable 12 mois |
| **Abonnement de base** (OCR, MCP) | story suivante (§F19) | rôle `CUSTOMER` |

Renvois : « §F… » = ce document ; « §4 », « §9.5 », « §20 »… = document du routeur.

---

## F1. Principes et frontière

- **Le serveur ne crédite qu'à la réception d'un événement de paiement vérifié** (signature, montant, devise),
  jamais sur la foi d'un retour du navigateur.
- **alex-app.fr facture** ; le prestataire de paiement **encaisse** seulement (ses propres factures et reçus sont
  désactivés).
- **Indépendant du prestataire** : un port `PaymentProvider`, un adaptateur par prestataire ; un `FakeProvider`
  permet de tester tout le circuit sans Stripe.
- **Un abonnement chez le prestataire par produit** (décision) : l'abonnement IA se résilie sans toucher à
  l'abonnement de base ; chaque produit a son cycle et sa facture.
- **Les droits portent les rôles** : un abonnement crée un **droit** (`entitlement`), le droit porte un rôle ; le
  rôle n'est jamais posé à la main pour un rôle géré (§F4).
- **Frontière avec les modules métier** : `billing` appelle des **fulfillments** (§F3) ; le module `llm` en fournit
  deux (crédits inclus, recharges). `billing` n'importe aucune classe de `llm`, `llm` n'importe aucune classe de
  Stripe.
- **Paramètres métier en base**, modifiables par l'API admin (§F13).

## F2. Catalogue : produits et prix

**Produit** (`billing_product`) : ce que l'on vend.

| Champ | Rôle |
|---|---|
| `code`, `display_name`, `description` | `ia-essentiel`, « Assistant IA — Essentiel » |
| `kind` | `SUBSCRIPTION` (récurrent) ou `ONE_OFF` (achat ponctuel) |
| `family` | regroupe les produits **exclusifs** entre eux : un compte a au plus un abonnement vivant par famille (`BASE`, `LLM`) ; changer d'offre = changer de produit dans la famille |
| `fulfillments` | ce qui se passe une fois payé (§F3) : `{ROLE}` (abonnement de base), `{ROLE, LLM_ALLOWANCE}` (abonnement IA), `{LLM_CREDITS}` (recharge) |
| `grants_role` | rôle accordé par le fulfillment `ROLE` : `CUSTOMER`, `LLM_ROUTER` |
| `config` jsonb | paramètres propres aux fulfillments, **validés par eux** : `{"llm_plan": "essentiel"}`, `{"credits_micro_eur": 50000000, "validity_days": 365, "allowed_llm_plans": []}` |
| `eligible_roles` | rôles requis pour acheter : abonnement IA → `{CUSTOMER, FREEBIE}`, recharge → `{LLM_ROUTER}` |
| `purchasable` | vendu en ligne ; `false` = accordé par l'admin seulement (essai, partenaire) |
| `active`, `sort_order` | |

**Prix** (`billing_price`) : montant HT, taux de TVA, devise (EUR), intervalle (`NONE` pour un achat ponctuel,
`MONTH`, `YEAR`), **référence du prix chez le prestataire** (`external_price_ref`), actif.

- Un prix **utilisé** (commande, abonnement, facture) n'est **jamais modifié** : un changement de tarif crée un
  nouveau prix (les prix sont aussi immuables chez Stripe). Au plus un prix actif par produit et intervalle.
- Les abonnés existants gardent leur prix jusqu'à une **migration explicite** (§F13).
- Le site n'a aucun prix en dur : il lit le catalogue (`GET /account/billing/products`), filtré selon les
  `eligible_roles` du compte.

## F3. Fulfillments : ce que fait un produit une fois payé

Interface implémentée par les modules métier, appelée par `billing` **dans la transaction** qui traite
l'événement de paiement :

```java
public interface Fulfillment {
    String code();                                          // "ROLE", "LLM_ALLOWANCE", "LLM_CREDITS"
    void validateConfig(BillingProduct product);            // à l'enregistrement du produit (400 sinon)
    default void onOrderPaid(Order order) {}                 // achat ponctuel confirmé
    default void onOrderRefunded(Order order, long refundedCents) {}
    default void onDispute(Order order, DisputeState state) {}   // OPENED, WON, LOST
    default void onSubscriptionStarted(Subscription s, Period p) {}
    default void onSubscriptionRenewed(Subscription s, Period p) {}
    default void onSubscriptionChanged(Subscription s, BillingProduct from, BillingProduct to, Period p) {}
    default void onSubscriptionEnded(Subscription s) {}      // résiliation effective ou fin de grâce
    default void onAdminGrant(Entitlement e) {}              // accès manuel (§F4)
    default void onAdminGrantEnded(Entitlement e) {}
}
```

| Fulfillment | Module | Fait |
|---|---|---|
| `ROLE` | `billing.entitlement` | crée / termine le **droit** et synchronise le rôle (§F4) |
| `LLM_ALLOWANCE` | `llm.credits` | ouvre la **période** de crédits inclus aux dates de l'abonnement (§20.2 du routeur) ; en change à un changement d'offre |
| `LLM_CREDITS` | `llm.credits` | crée le **lot** de crédits ; retire le restant au remboursement ; gèle / dégèle / débite au litige (§20.4 du routeur) |

Les fulfillments sont des beans Spring découverts par leur `code()` ; un produit qui cite un code inconnu est
refusé à l'enregistrement. Une exception dans un fulfillment annule la transaction : l'événement est marqué
`FAILED` (le prestataire le renverra) et les admins sont alertés.

## F4. Droits et rôles gérés

**Droit** (`entitlement`) : « ce compte a ce rôle, pour cette raison, jusqu'à quand ».

| Source | Créé par | Fin |
|---|---|---|
| `SUBSCRIPTION` | fulfillment `ROLE` à `onSubscriptionStarted` | `onSubscriptionEnded` (résiliation effective, fin de grâce d'un impayé) |
| `ADMIN` | `POST /admin/users/{id}/entitlements {productCode, validUntil?, reason}` — le produit (vendable ou non) dit quel rôle et, pour l'IA, quelle offre | `valid_until`, retrait manuel |

**Rôles gérés** (`managed_role`) : un rôle géré est présent dans `app_user.roles` **si et seulement si** au moins
un droit actif le porte. `RoleSync.sync(userId)` est le seul code qui l'ajoute ou le retire (à chaque création,
fin ou retrait de droit, et par une tâche quotidienne pour les `valid_until`). `PUT /admin/users/{id}/roles`
refuse un rôle géré (`400`, « passer par les droits »).

**Politique au retrait**, propre à chaque rôle (`managed_role.on_removal`) :

| Rôle | Géré depuis | Au retrait |
|---|---|---|
| `LLM_ROUTER` | cette story | `KEEP_DEVICES` : les appareils restent connectés (OCR, sauvegarde) ; les clés `alx_` sont refusées tant que le rôle manque (§9.5 du routeur) |
| `CUSTOMER` | story « abonnement de base » | `REVOKE_DEVICES` : comportement actuel (`revokeAllForUser(…, "ROLES_CHANGED")`), l'OCR et MCP sont réellement perdus |

Les rôles non gérés (`USER`, `ADMIN`, `FREEBIE`, `BACKUP_BETA`, et `CUSTOMER` jusqu'à la story suivante) restent
posés à la main comme aujourd'hui.

## F5. Achat ponctuel (commande)

Cycle de vie de `billing_order` :

```
CREATED ──checkout ouvert──► PENDING_PAYMENT ──paiement confirmé──► PAID ──remboursement partiel──► PARTIALLY_REFUNDED
   │                              │  │                                │ └──remboursement total──► REFUNDED
   │                              │  └──échec (ex. SEPA refusé)──► FAILED
   │                              └──abandon (24 h)──► EXPIRED       └──litige──► DISPUTED ──gagné──► PAID
   └──(jamais d'état sauté ; un événement qui ferait reculer l'état est ignoré et tracé)    └──perdu──► REFUNDED
```

1. `POST /account/billing/checkout {priceId}` — prix d'un produit `ONE_OFF` (ou `SUBSCRIPTION`, §F6). Contrôles :
   produit actif et `purchasable`, rôle dans `eligible_roles`, contrôles propres au fulfillment (ex. recharge
   autorisée pour l'offre IA du compte), **profil de facturation complet** (achat entre professionnels : raison
   sociale, adresse, SIREN, n° de TVA), identité du vendeur saisie (sinon `503 billing_not_configured`), au plus
   `billing.checkout.max-pending` commandes en attente, `RateLimiter`. Création de la commande avec produit, prix,
   TVA et **copie du profil de facturation figés**, puis demande au prestataire d'une page de paiement →
   `{orderId, checkoutUrl}`.
2. Le navigateur paie chez le prestataire puis revient sur `/compte/achats?commande=<id>` ; la page **interroge**
   `GET /account/billing/orders/{id}` jusqu'à `PAID` (ou « paiement en cours de confirmation »).
3. Événement `PAYMENT_SUCCEEDED` : vérification **montant et devise = commande**, passage `PAID`, **fulfillments**
   (`onOrderPaid`), **facture acquittée** (§F10), e-mail `BILLING_ORDER_PAID`, le tout dans **une** transaction.
   Montant différent → commande laissée en attente + `BILLING_ADMIN_PAYMENT_ANOMALY`.

## F6. Abonnements

- `POST /account/billing/checkout {priceId}` sur un prix récurrent → page de souscription du prestataire.
  Refusé si le compte a déjà un abonnement vivant dans la **même famille** (il faut changer d'offre, pas souscrire
  deux fois).
- **Un abonnement chez le prestataire par produit souscrit** ; un compte peut avoir un abonnement `BASE` et un
  abonnement `LLM` en parallèle, chacun avec sa facture.
- Événements : `SUBSCRIPTION_ACTIVATED` → `ACTIVE`, `onSubscriptionStarted` (droit, période), facture ;
  `RENEWED` (échéance payée) → `onSubscriptionRenewed`, facture de la période ; `PAST_DUE` → grâce
  (`billing.subscription.grace-period`, 7 j), e-mail, le droit est conservé pendant la grâce ; au-delà ou
  `CANCELED` effectif → `onSubscriptionEnded`.
- **Changer d'offre** (même famille) : `POST /account/billing/subscriptions/{id}/change {priceId}` → changement de
  prix chez le prestataire (il calcule la proration et l'encaisse) ; à la confirmation, `onSubscriptionChanged`
  (pour l'IA : nouvelle période avec les crédits inclus de la nouvelle offre) et facture de la régularisation.
- **Résilier** : en fin de période (`cancel_at_period_end`) depuis l'espace client du prestataire
  (`POST /account/billing/portal`) ou par l'admin.
- Changement de tarif d'un produit : nouveau prix ; les abonnés restent sur l'ancien jusqu'à
  `POST /admin/billing/products/{id}/migrate-subscribers {toPriceId, effective: NEXT_PERIOD}`, précédé d'un e-mail.

## F7. Remboursements et litiges

- **Remboursement** : admin uniquement en V1 (achat entre professionnels : pas de droit de rétractation ; règles
  dans les CGV). `POST /admin/billing/orders/{id}/refund {amountCents?, reason, force?}` (ou sur une facture
  d'abonnement). À la **confirmation** du prestataire : `onOrderRefunded` (le fulfillment décide : une recharge
  retire au plus le **restant** non consommé, au-delà seulement avec `force`), **avoir** automatique.
- **Litige** (contestation bancaire) : `DISPUTE_OPENED` → commande `DISPUTED`, `onDispute(OPENED)` (recharge : lot
  gelé), e-mail admin ; `WON` → `onDispute(WON)` ; `LOST` → `onDispute(LOST)` + avoir.
- Un remboursement d'abonnement ne retire pas le droit : l'admin résilie s'il le faut.

## F8. Interface avec le prestataire de paiement

**Sortant** — `PaymentProvider` :

| Opération | Usage |
|---|---|
| `upsertCustomer(user, billingProfile)` | client chez le prestataire, mis à jour à chaque modification du profil |
| `createCheckout(order)` | page de paiement d'une commande (idempotence = `order.id`, métadonnées `order_id`, `user_id`) |
| `createSubscriptionCheckout(user, price)` | page de souscription |
| `changeSubscription(subscription, price)` | changement d'offre avec proration |
| `cancelSubscription(subscription, atPeriodEnd)` | résiliation (admin) |
| `createPortalSession(user)` | moyens de paiement, résiliation (historique des factures du prestataire masqué) |
| `refund(payment, amountCents)` | remboursement |
| `fetchEvent(eventId)` | relecture d'un événement (rejeu admin) |
| `checkPrice(externalPriceRef)` | montant, devise et intervalle du prix chez le prestataire (contrôle admin) |
| `healthCheck()` | clé valide, point d'événements déclaré et abonné aux bons types |

**Entrant** — `POST /payments/webhook/{provider}` (public, hors session, hors CSRF) :
- corps **brut** conservé pour la **vérification de signature** (secret du point d'événements, tolérance 5 min) ;
  signature absente ou fausse → `400`, rien n'est écrit ;
- **idempotence** : `payment_event (provider, event_id)` unique ;
- l'adaptateur **traduit** en événements normalisés, seuls connus du reste du code :

| Normalisé | Effet |
|---|---|
| `CHECKOUT_COMPLETED` (paiement différé, ex. SEPA) | commande reste `PENDING_PAYMENT` |
| `PAYMENT_SUCCEEDED` | §F5 étape 3 |
| `PAYMENT_FAILED` | `FAILED`, e-mail `BILLING_PAYMENT_FAILED` |
| `CHECKOUT_EXPIRED` | `EXPIRED` |
| `REFUNDED (montant cumulé)` | §F7 |
| `DISPUTE_OPENED` / `DISPUTE_WON` / `DISPUTE_LOST` | §F7 |
| `SUBSCRIPTION_ACTIVATED` / `RENEWED (période, montant)` / `CHANGED` / `PAST_DUE` / `CANCELED` | §F6 |
| factures et reçus du prestataire | ignorés : seules les factures d'alex-app.fr font foi |
| `CUSTOMER_UPDATED` | ignoré (la source de vérité du profil est alex-app.fr) |

- **ordre non garanti** : la machine à états ignore un recul (`IGNORED`) ; un événement pour une commande ou un
  abonnement inconnu est conservé (`FAILED`) et signalé ;
- traitement **dans la transaction** de l'enregistrement, `2xx` après validation, `5xx` en cas d'erreur (le
  prestataire réessaie) ;
- `FakeProvider` : page locale « Payer / Refuser / Abandonner » et commandes de test (renouveler, impayé, litige)
  qui émettent les mêmes événements signés.

**Configuration** (environnement : secrets d'infrastructure) : `ALEX_PAYMENT_PROVIDER` (`fake` / `stripe` /
`disabled`, défaut `disabled`), `ALEX_PAYMENT_SECRET_KEY` (clé à **droits restreints**), `ALEX_PAYMENT_WEBHOOK_SECRET`,
`ALEX_PAYMENT_MODE` (`test` / `live`, vérifié contre le `livemode` des événements).

## F9. Identité de facturation du client

- Source : `billing_profile` (existant, normalisé par `BillingRules`) ; à chaque modification, `upsertCustomer` via
  une file asynchrone (`CustomerSync`, sur le modèle de l'`Outbox`).
- Chaque commande, abonnement et facture **fige** une copie de l'acheteur.
- Pas de données de carte chez alex-app.fr (pages hébergées par le prestataire).

## F10. Factures émises par alex-app.fr

**Quand** : commande payée → facture **acquittée** (même transaction que le fulfillment) ; échéance d'abonnement
payée → facture acquittée de la période ; changement d'offre → facture de la régularisation ; remboursement ou
litige perdu → **avoir** sur la facture d'origine ; avoir manuel de l'admin. Jamais de facture pour un paiement
échoué ou en attente.

**Numérotation** : continue, chronologique, **sans trou**, par série et par année (`F2027-000123`,
`AV2027-000004`), compteur `invoice_sequence` verrouillé (`FOR UPDATE`) dans la transaction qui émet (pas de
séquence PostgreSQL : elle laisse des trous).

**Contenu** (mentions obligatoires entre professionnels) : numéro, date ; **vendeur** (`billing_seller`, versionné)
; **acheteur** (copie figée : raison sociale, adresse, **SIREN**, n° de TVA) ; lignes décrites par le produit
(« Assistant IA — Essentiel, janvier 2027 », « Crédits IA — recharge 50 € »), quantité, prix unitaire HT, taux et
montant de TVA, totaux HT / TVA / TTC ; date de paiement ; catégorie d'opération (prestation de services) ;
option TVA sur les débits le cas échéant ; pénalités de retard et indemnité forfaitaire de 40 € ; mention de TVA
selon le régime (franchise en base : « TVA non applicable, art. 293 B du CGI » ; acheteur d'un autre État de l'UE
avec n° de TVA : autoliquidation). Aucun détail technique (tokens, modèles).

**Format** : **Factur-X** (PDF/A-3 + XML CII, profil EN 16931), généré **une fois**, stocké en base (`pdf` +
SHA-256) ; **immuable** (trigger : aucune modification hors statut de transmission, aucune suppression).
Bibliothèque envisagée : Mustangproject (Apache 2.0, PDFBox) — nouvelle dépendance à valider ; XML validé en test.

## F11. Facturation électronique

Émission via une **plateforme agréée** obligatoire pour les PME et micro-entreprises au **1er septembre 2027**
(réception obligatoire depuis le 1er septembre 2026), avec transmission des données de paiement (prestations de
services). Port `EInvoicingPlatform` (`submit`, `status`, réception des statuts), plateforme et identifiants
configurés par l'admin (§F13). D'ici là `einvoice_status = NOT_REQUIRED` ; rappel admin à partir du 1er juin 2027
si aucune plateforme n'est active.

## F12. Comptabilité et conservation

- Chiffre d'affaires HT par produit, famille et mois ; export des factures et avoirs (CSV + PDF) pour
  l'expert-comptable.
- **Produits constatés d'avance** : fournis par les modules métier via `DeferredRevenueSource` (crédits IA non
  consommés : module `llm` ; part non échue des abonnements payés d'avance : `billing`).
- **Conservation** (10 ans) : commandes, abonnements, factures, avoirs : `ON DELETE RESTRICT` / `SET NULL` ; à la
  suppression d'un compte, les abonnements sont résiliés chez le prestataire et le titulaire est **anonymisé** sur
  ces lignes (les factures gardent leur copie figée de l'acheteur, comme la loi l'exige).
- **Événements de paiement** : `payload` (données personnelles) vidé après 13 mois
  (`billing.event-payload-retention`).
- **RGPD** : le prestataire de paiement est un sous-traitant (registre, CGV).

## F13. Paramètres métier configurés par l'admin

Tout le métier se règle en base par l'API admin ; seuls les secrets d'infrastructure et les réglages lus au
démarrage restent dans l'environnement.

| Paramètre | Où | API admin | Règles |
|---|---|---|---|
| **Identité de facturation** d'alex-app.fr | `billing_seller` (versionnée) | `GET`, `POST /admin/billing/seller`, `POST /admin/billing/seller/preview` (spécimen Factur-X non numéroté, filigrane « SPÉCIMEN ») | contrôles SIREN / SIRET / TVA (`BillingRules`) ; version utilisée jamais modifiée ; sans identité : `503 billing_not_configured` au checkout |
| **Produits** | `billing_product` | `GET`, `POST /admin/billing/products`, `PATCH /admin/billing/products/{id}` | `config` validée par les fulfillments ; pas de suppression d'un produit vendu (désactiver) |
| **Prix** | `billing_price` | `POST /admin/billing/products/{id}/prices`, `PATCH /admin/billing/prices/{id}` (activer / désactiver seulement), `POST /admin/billing/prices/{id}/check` (prix chez le prestataire identique), `POST /admin/billing/products/{id}/migrate-subscribers` | un prix utilisé n'est jamais modifié |
| **Plateforme de facturation électronique** | `einvoicing_platform` | `GET`, `POST /admin/billing/einvoicing`, `PATCH …/{id}`, `PUT …/{id}/credentials` (écriture seule, chiffrée), `POST …/{id}/test`, `POST …/{id}/activate` | une seule active ; mode `TEST` / `LIVE` |
| **Rôles gérés** | `managed_role` | lecture seule par l'API (changé par migration : un rôle géré change le comportement du code) | §F4 |
| **Réglages d'exploitation** | `app_setting` | `GET`, `PATCH /admin/settings` | typés, bornés, appliqués sans redémarrage |

`app_setting` est commun à toute l'application (le routeur y range les siens, §20.14 du routeur). Réglages de la
facturation :

| Clé | Défaut | Bornes |
|---|---|---|
| `billing.checkout.max-pending` | 5 | 1–20 |
| `billing.checkout.expiry` | 24 h | 1–72 h |
| `billing.subscription.grace-period` | 7 j | 0–30 j |
| `billing.event-payload-retention` | 13 mois | ≥ 6 mois |

Les actions sensibles (identité du vendeur, prix, remboursements, avoirs, droits accordés à la main, identifiants
de la plateforme) exigent la **confirmation du mot de passe** et préviennent tous les admins (même mécanisme que
§5.4 du routeur). Toute écriture est tracée dans `admin_event`.

## F14. E-mails

Client : `BILLING_ORDER_PAID` (avec lien vers la facture), `BILLING_PAYMENT_FAILED`, `BILLING_SUBSCRIPTION_STARTED`,
`BILLING_SUBSCRIPTION_RENEWED`, `BILLING_SUBSCRIPTION_PAST_DUE`, `BILLING_SUBSCRIPTION_ENDED`,
`BILLING_SUBSCRIPTION_PRICE_CHANGE` (préavis), `BILLING_REFUND_ISSUED`, `BILLING_INVOICE_ISSUED` (lien de
téléchargement depuis `/compte`, jamais de lien public). Les e-mails propres à un produit (crédits IA ajoutés,
bientôt expirés, accès IA terminé) sont envoyés par son module.
Admins : `BILLING_ADMIN_PAYMENT_ANOMALY`, `BILLING_ADMIN_DISPUTE`, `BILLING_ADMIN_FULFILLMENT_FAILED`,
`ADMIN_SENSITIVE_ACTION`.

## F15. API

**Client** (session du site + CSRF)

| Méthode et route | Rôle |
|---|---|
| `GET /account/billing` / `PUT /account/billing` (existants) | profil de facturation (copié chez le prestataire) |
| `GET /account/billing/products` | catalogue achetable par ce compte (produits, prix HT / TTC) |
| `POST /account/billing/checkout {priceId}` | commande ou souscription → page de paiement |
| `GET /account/billing/orders`, `GET /account/billing/orders/{id}` | commandes, état, facture |
| `GET /account/billing/subscriptions` | abonnements (produit, état, période, résiliation prévue) |
| `POST /account/billing/subscriptions/{id}/change {priceId}` | changer d'offre dans la famille |
| `POST /account/billing/portal` | espace client du prestataire (carte, résiliation) |
| `GET /account/billing/invoices`, `GET /account/billing/invoices/{id}.pdf` | factures et avoirs (titulaire uniquement) |
| `GET /account/billing/entitlements` | droits du compte (rôle, source, échéance) |

**Public** : `POST /payments/webhook/{provider}` (signé).

**Admin** (rôle `ADMIN`, session + CSRF ; **⚿** = confirmation du mot de passe)

| Domaine | Lecture | Écriture |
|---|---|---|
| Produits et prix | catalogue complet, abonnés par prix | création ⚿, modification ⚿, prix ⚿, contrôle chez le prestataire, migration des abonnés ⚿ |
| Droits d'un compte | `GET /admin/users/{id}/entitlements` | `POST` (accès manuel ⚿), `DELETE …/{entitlementId}` (accès manuel seulement) |
| Abonnements | `GET /admin/billing/subscriptions?status&product&userId`, `GET /admin/users/{id}/subscriptions` | `POST …/{id}/cancel {atPeriodEnd}` ⚿ |
| Commandes | `GET /admin/billing/orders?status&from&to&userId`, détail avec événements | `POST …/{id}/refund` ⚿, `POST …/{id}/sync` (relit l'état chez le prestataire) |
| Factures et avoirs | `GET /admin/billing/invoices?from&to&kind&userId`, détail, PDF, `GET …/export`, `GET …/sequence-check` | **aucune modification** ; `POST …/{id}/credit-note` ⚿, `POST …/{id}/einvoice/retry` |
| Vendeur | versions | nouvelle version ⚿, spécimen |
| Plateforme de facturation électronique | configuration (sans secret), état, dernier test | création, identifiants ⚿, test, activation ⚿ |
| Événements de paiement | `GET /admin/billing/events?status&type&from&to`, détail | `POST …/{provider}/{id}/replay` |
| Prestataire | `POST /admin/billing/provider/test` (`healthCheck`) | — |
| Tableau de bord | `GET /admin/billing/dashboard` (chiffre d'affaires HT par produit, abonnés actifs par produit, impayés, litiges, produits constatés d'avance) | — |
| Réglages | `GET /admin/settings` | `PATCH /admin/settings` |
| Journal | `GET /admin/events?from&to&target` | — |

**Écrans du site** (stories frontend) : « Abonnements et achats » (catalogue, souscription, changement d'offre,
retour de paiement, portail), « Factures », profil de facturation (existant, obligatoire avant achat) ; côté
admin : produits et prix, comptes (onglets droits, abonnements, commandes), commandes, factures, événements,
vendeur, facturation électronique, tableau de bord, réglages.

## F16. Tables

Migration **`V2`** (lot 1 du routeur, premier à en avoir besoin) : `admin_event`, `app_setting`. Migration **`V3`**
(lot 2 : le catalogue et les droits sont nécessaires avant le paiement, pour les accès accordés par l'admin) :
`billing_product`, `billing_price`, `managed_role`, `entitlement`, rôle `LLM_ROUTER`. Migration **`V5`** (lot 5) :
tout le reste.

```sql
-- ===== V3 : catalogue, droits (admin_event et app_setting : V2, voir plus bas) =====

ALTER TABLE app_user DROP CONSTRAINT app_user_roles_known;
ALTER TABLE app_user ADD CONSTRAINT app_user_roles_known
    CHECK (roles <@ ARRAY['USER', 'ADMIN', 'CUSTOMER', 'FREEBIE', 'BACKUP_BETA', 'LLM_ROUTER']);

CREATE TABLE billing_product (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE CHECK (code ~ '^[a-z0-9][a-z0-9-]{1,63}$'),
    display_name text NOT NULL,
    description text,
    kind text NOT NULL CHECK (kind IN ('SUBSCRIPTION', 'ONE_OFF')),
    family text NOT NULL,                        -- BASE, LLM, LLM_CREDITS…
    fulfillments text[] NOT NULL CHECK (cardinality(fulfillments) > 0),
    grants_role text,                            -- requis si 'ROLE' ∈ fulfillments
    config jsonb NOT NULL DEFAULT '{}'::jsonb,   -- validé par les fulfillments
    eligible_roles text[] NOT NULL DEFAULT '{}',
    purchasable boolean NOT NULL DEFAULT false,
    active boolean NOT NULL DEFAULT false,
    sort_order integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (('ROLE' = ANY (fulfillments)) = (grants_role IS NOT NULL))
);

CREATE TABLE billing_price (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    product_id uuid NOT NULL REFERENCES billing_product(id),
    amount_ht_cents integer NOT NULL CHECK (amount_ht_cents >= 0),
    vat_rate_bp integer NOT NULL DEFAULT 2000 CHECK (vat_rate_bp BETWEEN 0 AND 10000),
    currency text NOT NULL DEFAULT 'EUR' CHECK (currency = 'EUR'),
    billing_interval text NOT NULL CHECK (billing_interval IN ('NONE', 'MONTH', 'YEAR')),
    external_price_ref text,                     -- price_… chez Stripe
    active boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX billing_price_one_active ON billing_price (product_id, billing_interval) WHERE active;
-- un prix référencé par une commande, un abonnement ou une facture n'est plus modifiable (trigger, sauf `active`)

CREATE TABLE managed_role (
    role text PRIMARY KEY,
    on_removal text NOT NULL CHECK (on_removal IN ('KEEP_DEVICES', 'REVOKE_DEVICES'))
);
INSERT INTO managed_role VALUES ('LLM_ROUTER', 'KEEP_DEVICES');
-- story « abonnement de base » : INSERT ('CUSTOMER', 'REVOKE_DEVICES') + un droit ADMIN pour chaque CUSTOMER existant

CREATE TABLE entitlement (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    role text NOT NULL REFERENCES managed_role(role),
    product_id uuid NOT NULL REFERENCES billing_product(id),    -- dit le rôle et, pour l'IA, l'offre
    source text NOT NULL CHECK (source IN ('SUBSCRIPTION', 'ADMIN')),
    subscription_id uuid,                        -- FK ajoutée en V5
    valid_from timestamptz NOT NULL DEFAULT now(),
    valid_until timestamptz,
    ended_at timestamptz,
    granted_by uuid REFERENCES app_user(id),
    reason text,
    CHECK ((source = 'SUBSCRIPTION') = (subscription_id IS NOT NULL)),
    CHECK ((source = 'ADMIN') = (granted_by IS NOT NULL AND reason IS NOT NULL))
);
CREATE INDEX entitlement_live ON entitlement (user_id) WHERE ended_at IS NULL;

-- ===== V2 (créées avec la configuration du routeur) =====

CREATE TABLE admin_event (                       -- journal des actions admin (routeur et facturation)
    id bigserial PRIMARY KEY,
    admin_id uuid NOT NULL REFERENCES app_user(id),
    target text NOT NULL,
    action text NOT NULL,
    detail jsonb NOT NULL,                       -- avant / après, sans secret
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE app_setting (
    key text PRIMARY KEY,
    value jsonb NOT NULL,
    updated_by uuid NOT NULL REFERENCES app_user(id),
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- ===== V5 : paiement, commandes, abonnements, factures =====

CREATE TABLE payment_customer (
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    external_id text NOT NULL,
    billing_synced_at timestamptz,
    PRIMARY KEY (user_id, provider),
    UNIQUE (provider, external_id)
);

CREATE TABLE billing_order (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid REFERENCES app_user(id) ON DELETE SET NULL,   -- pièce comptable : anonymisée, pas supprimée
    product_id uuid NOT NULL REFERENCES billing_product(id),
    price_id uuid NOT NULL REFERENCES billing_price(id),
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    status text NOT NULL CHECK (status IN ('CREATED', 'PENDING_PAYMENT', 'PAID', 'FAILED', 'EXPIRED',
                                           'PARTIALLY_REFUNDED', 'REFUNDED', 'DISPUTED')),
    amount_ht_cents integer NOT NULL,            -- figés à la création
    vat_cents integer NOT NULL,
    total_cents integer NOT NULL,
    currency text NOT NULL DEFAULT 'EUR',
    product_snapshot jsonb NOT NULL,             -- produit et config au moment de l'achat (ex. crédits, validité)
    buyer_snapshot jsonb NOT NULL,
    external_checkout_id text UNIQUE,
    external_payment_id text UNIQUE,
    checkout_expires_at timestamptz,
    refunded_cents integer NOT NULL DEFAULT 0 CHECK (refunded_cents >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    paid_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (total_cents = amount_ht_cents + vat_cents),
    CHECK (refunded_cents <= total_cents)
);
CREATE INDEX billing_order_user ON billing_order (user_id, created_at DESC);

CREATE TABLE billing_subscription (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid REFERENCES app_user(id) ON DELETE SET NULL,
    product_id uuid NOT NULL REFERENCES billing_product(id),
    price_id uuid NOT NULL REFERENCES billing_price(id),
    family text NOT NULL,
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    external_id text NOT NULL UNIQUE,
    status text NOT NULL CHECK (status IN ('INCOMPLETE', 'ACTIVE', 'PAST_DUE', 'CANCELED')),
    current_period_start timestamptz,
    current_period_end timestamptz,
    cancel_at_period_end boolean NOT NULL DEFAULT false,
    grace_until timestamptz,
    buyer_snapshot jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX billing_subscription_one_live_per_family
    ON billing_subscription (user_id, family) WHERE status <> 'CANCELED';

ALTER TABLE entitlement ADD FOREIGN KEY (subscription_id) REFERENCES billing_subscription(id);

CREATE TABLE billing_seller (
    id serial PRIMARY KEY,
    valid_from timestamptz NOT NULL UNIQUE,
    legal_name text NOT NULL,
    legal_form text NOT NULL,
    share_capital text,
    address text NOT NULL,
    siren text NOT NULL CHECK (siren ~ '^[0-9]{9}$'),
    siret text CHECK (siret IS NULL OR siret ~ '^[0-9]{14}$'),
    rcs text,
    vat_number text,
    vat_regime text NOT NULL CHECK (vat_regime IN ('STANDARD', 'FRANCHISE')),
    vat_on_debits boolean NOT NULL DEFAULT false,
    late_payment_terms text NOT NULL,
    contact_email text NOT NULL,
    created_by uuid NOT NULL REFERENCES app_user(id)
);

CREATE TABLE invoice_sequence (
    series text NOT NULL CHECK (series IN ('F', 'AV')),
    year integer NOT NULL,
    last_number integer NOT NULL DEFAULT 0,
    PRIMARY KEY (series, year)
);

CREATE TABLE invoice (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    number text NOT NULL UNIQUE,
    kind text NOT NULL CHECK (kind IN ('INVOICE', 'CREDIT_NOTE')),
    user_id uuid REFERENCES app_user(id) ON DELETE SET NULL,
    order_id uuid REFERENCES billing_order(id),
    subscription_id uuid REFERENCES billing_subscription(id),
    corrects_invoice_id uuid REFERENCES invoice(id),
    seller_id integer NOT NULL REFERENCES billing_seller(id),
    buyer_snapshot jsonb NOT NULL,
    lines jsonb NOT NULL,
    operation_category text NOT NULL DEFAULT 'SERVICES',
    total_ht_cents integer NOT NULL,
    total_vat_cents integer NOT NULL,
    total_ttc_cents integer NOT NULL,
    vat_mention text,
    issued_at timestamptz NOT NULL,
    paid_at timestamptz,
    period_start timestamptz,
    period_end timestamptz,
    pdf bytea NOT NULL,
    pdf_sha256 bytea NOT NULL CHECK (octet_length(pdf_sha256) = 32),
    einvoice_status text NOT NULL DEFAULT 'NOT_REQUIRED'
        CHECK (einvoice_status IN ('NOT_REQUIRED', 'PENDING', 'SENT', 'ACCEPTED', 'REJECTED')),
    einvoice_ref text,
    CHECK (total_ttc_cents = total_ht_cents + total_vat_cents),
    CHECK ((kind = 'CREDIT_NOTE') = (corrects_invoice_id IS NOT NULL)),
    CHECK (num_nonnulls(order_id, subscription_id) = 1)
);
-- immuable : aucune mise à jour hors einvoice_*, aucune suppression (trigger)

CREATE TABLE payment_event (
    provider text NOT NULL,
    event_id text NOT NULL,
    type text NOT NULL,
    normalized text,
    received_at timestamptz NOT NULL DEFAULT now(),
    processed_at timestamptz,
    status text NOT NULL CHECK (status IN ('RECEIVED', 'PROCESSED', 'IGNORED', 'FAILED')),
    error text,
    payload jsonb NOT NULL,                      -- vidé après billing.event-payload-retention
    PRIMARY KEY (provider, event_id)
);

CREATE TABLE einvoicing_platform (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE,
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

CREATE TABLE customer_sync_queue (               -- copie du profil de facturation chez le prestataire
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    requested_at timestamptz NOT NULL DEFAULT now(),
    attempts integer NOT NULL DEFAULT 0,
    last_error text
);
```

## F17. Organisation du code

Paquet `fr.alex_app.api.billing`, à côté de `account` :

```
billing/
  BillingProperties          prestataire, mode, secrets (environnement)
  catalog/      ProductRepository, PriceRepository, CatalogService, CatalogController (/account/billing/products)
  fulfillment/  Fulfillment (interface), FulfillmentRegistry, events (Order, Subscription, Period, DisputeState)
  entitlement/  EntitlementRepository, RoleSync (rôles gérés, politique au retrait), RoleFulfillment ("ROLE"),
                EntitlementExpiryJob
  checkout/     CheckoutService, OrderRepository, OrderController (/account/billing/checkout, /orders)
  subscription/ SubscriptionRepository, SubscriptionService, SubscriptionController
  payments/     PaymentProvider (port), FakeProvider (+ page de test), PaymentWebhookController,
                PaymentEventProcessor (normalisation, machine à états, idempotence), CustomerSync
  payments/stripe/  StripeProvider (lot 8)
  invoicing/    InvoiceService (émission, numérotation, avoirs), FacturXRenderer, SellerRepository, InvoiceController
  einvoicing/   EInvoicingPlatform (port), EInvoicingService (lot 9)
  admin/        BillingAdminController(s), AdminConfirmation (confirmation du mot de passe), AdminEvents
  reporting/    DeferredRevenueSource (interface), BillingDashboard, InvoiceExport
common/
  settings/     AppSettings (réglages typés, bornes, cache), SettingsAdminController
```

Code existant à modifier : `SecurityConfig` (`/payments/webhook/**` public et hors CSRF), `AdminService.setRoles`
(refuse les rôles gérés ; le retrait par `RoleSync` applique `on_removal`), `AccountService` (suppression : résilier,
anonymiser), `AccountController.PUT /account/billing` (file `CustomerSync`), `Outbox` / `MailTemplates`
(modèles `BILLING_*`), `RetentionJob` (payload des événements).

## F18. Tests

- **Catalogue** : `config` refusée par le fulfillment concerné ; prix utilisé non modifiable ; un seul prix actif
  par intervalle ; catalogue filtré par `eligible_roles`.
- **Droits** : accès manuel → rôle posé ; fin du dernier droit → rôle retiré ; `KEEP_DEVICES` → aucun appareil
  déconnecté ; `REVOKE_DEVICES` → appareils déconnectés (test prêt pour la story suivante, sur un rôle de test) ;
  `PUT …/roles` avec un rôle géré → 400 ; expiration `valid_until` par la tâche quotidienne.
- **Commande** (avec `FakeProvider`) : circuit complet (checkout → événement signé → fulfillment → facture) ;
  retour navigateur sans événement → rien ; signature fausse → 400 sans écriture ; rejeu → sans effet ; désordre ;
  montant différent → anomalie ; paiement différé ; expiration ; remboursement partiel / total ; litige ;
  exception dans un fulfillment → transaction annulée, événement `FAILED`, alerte.
- **Abonnement** : activation (droit + facture), renouvellement (facture de période), impayé → grâce → fin,
  changement d'offre (proration, facture de régularisation, `onSubscriptionChanged`), deuxième souscription dans
  la même famille refusée, abonnements de deux familles en parallèle, `livemode` incohérent ignoré.
- **Factures** : numérotation sans trou sous concurrence et après une transaction annulée ; mentions ; régimes de
  TVA ; XML Factur-X valide (validateur EN 16931) ; immuabilité ; PDF au seul titulaire ; spécimen non numéroté.
- **Admin** : chaque route sécurisée (401 / 403 / CSRF), actions ⚿ refusées sans confirmation, `admin_event`
  écrit, secrets jamais relus.
- **Suppression de compte** : abonnements résiliés chez le prestataire, lignes comptables anonymisées, factures
  intactes.

## F19. Ce que fera la story « abonnement de base » (OCR, MCP)

Rien dans ce module, sauf des données et une migration :
1. produit `base-cabinet` (`SUBSCRIPTION`, famille `BASE`, `fulfillments = {ROLE}`, `grants_role = CUSTOMER`,
   `eligible_roles = {USER}`) et ses prix ;
2. migration : `managed_role ('CUSTOMER', 'REVOKE_DEVICES')` et un droit `ADMIN` (« historique ») pour chaque
   compte `CUSTOMER` existant, pour que `RoleSync` ne leur retire pas le rôle ;
3. écrans du site (souscription, passage `FREEBIE` → abonné) ;
4. règle métier éventuelle : l'abonnement IA exige-t-il l'abonnement de base (`eligible_roles = {CUSTOMER}` au lieu
   de `{CUSTOMER, FREEBIE}`) ?
