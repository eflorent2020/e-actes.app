# CONCEPTION — Facturation du compte (catalogue, abonnements, paiement, factures)

Statut : **proposition v5** (à valider avant implémentation) · Périmètre : `backend/` (Java) · Date : 2026-12-28

La facturation est un module **du compte utilisateur**, indépendant de ce qui est vendu. Il vend des
**produits**, encaisse par un **prestataire de paiement** (Stripe ou autre), **émet les factures** d'alex-app.fr et
accorde des **droits** (rôles). Il ne sait rien des tokens ni des modèles.

Ce que vend la **page de vente** (V1, abonnements mensuels payés par Stripe) :

| # | Offre | Produit (§F2) | Effet une fois payé |
|---|---|---|---|
| 1 | **Essai gratuit 30 jours** | pas un produit : **option d'essai** des offres 2 et 3, au choix du client (§F6.1) | les droits de l'offre choisie pendant l'essai, puis prélèvement automatique |
| 2 | **Abonnement sans IA (BYOK)** | `cabinet-byok`, famille `BASE` | rôle `CUSTOMER` (**OCR, MCP et sauvegarde**) + quota de sauvegarde ; l'assistant utilise la clé du cabinet |
| 3 | **Abonnement avec IA « Essentiel »** | `cabinet-ia-essentiel`, famille `BASE` | tout l'offre 2 + rôle `LLM_ROUTER` + **20 € de crédits IA inclus par mois** (**5 €** pour toute la durée de l'essai) |
| 4 | **Recharge de crédits IA** | `credits-ia-50`… (`ONE_OFF`) | lot de crédits IA valable 12 mois (réservée à l'offre 3) |

Les offres 2 et 3 sont **deux niveaux d'une même famille** : un seul abonnement chez le prestataire, on passe de
l'une à l'autre par un changement d'offre (§F6.2).

Renvois : « §F… » = ce document ; « §4 », « §9.5 », « §20 »… = document du routeur.

---

## F1. Principes et frontière

- **Le serveur ne crédite qu'à la réception d'un événement de paiement vérifié** (signature, montant, devise),
  jamais sur la foi d'un retour du navigateur.
- **alex-app.fr facture** ; le prestataire de paiement **encaisse** seulement (ses propres factures et reçus sont
  désactivés).
- **Indépendant du prestataire** : un port `PaymentProvider`, un adaptateur par prestataire ; un `FakeProvider`
  permet de tester tout le circuit sans Stripe.
- **Un abonnement chez le prestataire par famille** (au plus un vivant par famille ; décision) : les offres 2 et 3
  forment la famille `BASE`, on change de niveau sans créer un second abonnement. Une future option vendue à part
  (autre famille) aurait son propre abonnement, son cycle et sa facture.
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
| `tier` | rang dans la famille (offre 2 = 1, offre 3 = 2) : dit si un changement est une **montée** ou une **descente** (§F6.2) |
| `fulfillments` | ce qui se passe une fois payé (§F3) : `{ROLE}` (offre 2), `{ROLE, LLM_ALLOWANCE}` (offre 3), `{LLM_CREDITS}` (recharge) |
| `grants_roles` | **liste** des rôles accordés par le fulfillment `ROLE` : `{CUSTOMER}` (offre 2), `{CUSTOMER, LLM_ROUTER}` (offre 3) |
| `config` jsonb | paramètres propres aux fulfillments, **validés par eux** : `{"llm_plan": "essentiel", "trial_llm_plan": "essai"}`, `{"credits_micro_eur": 50000000, "validity_days": 365, "allowed_llm_plans": []}` |
| `eligible_roles` | rôles requis pour acheter : offres 2 et 3 → `{USER}` (tout compte, depuis la page de vente), recharge → `{LLM_ROUTER}` |
| `purchasable` | vendu en ligne ; `false` = accordé par l'admin seulement (essai, partenaire) |
| `active`, `sort_order` | |

**Prix** (`billing_price`) : montant HT, taux de TVA, devise (EUR), intervalle (`NONE` pour un achat ponctuel,
`MONTH`, `YEAR`), **référence du prix chez le prestataire** (`external_price_ref`), actif, et pour l'essai :
`trial_days` (30 pour la page de vente ; 0 = pas d'essai) et `trial_requires_payment_method` (vrai : **carte
demandée dès le début de l'essai**, condition du prélèvement automatique à son terme).

- **TVA chez le prestataire** : le prix y est le montant **TTC** prélevé (Stripe : `tax_behavior = inclusive`,
  Stripe Tax non utilisé : alex-app.fr émet les factures) ; `checkPrice` (§F8) vérifie montant TTC, devise,
  intervalle et activité avant activation. L'essai est posé par le checkout (`trial_days`), pas sur le prix.

- Un prix **utilisé** (commande, abonnement, facture) n'est **jamais modifié** : un changement de tarif crée un
  nouveau prix (les prix sont aussi immuables chez Stripe). Au plus un prix actif par produit et intervalle.
- Les abonnés existants gardent leur prix jusqu'à une **migration explicite** (§F13).
- Le site n'a aucun prix en dur. La **page de vente**, sans connexion, lit `GET /billing/catalog` (public) ; une
  fois connecté, `GET /account/billing/products` renvoie **tous** les produits vendables avec `eligible` et la
  raison (`ROLE_REQUIRED`, `TRIAL_ALREADY_USED`, `ALREADY_SUBSCRIBED`, `BILLING_PROFILE_INCOMPLETE`) au lieu de
  masquer ceux qu'il ne peut pas acheter (« recharge réservée à l'offre avec IA »).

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
    default void onTrialStarted(Subscription s, Period trial) {}   // droits pendant l'essai, sans paiement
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
| `ROLE` | `billing.entitlement` | crée / termine **un droit par rôle** de `grants_roles` et synchronise les rôles (§F4) ; au changement d'offre, ne touche qu'à la différence |
| `LLM_ALLOWANCE` | `llm.credits` | ouvre la **période** de crédits inclus aux dates de l'abonnement (§20.2 du routeur) ; pendant l'essai, avec l'offre IA d'essai (`config.trial_llm_plan`) ; en change ou la clôt à un changement d'offre |
| `BACKUP_QUOTA` | `backup` | fixe `app_user.backup_quota_bytes` au quota de l'offre (`config.backup_quota_bytes`, 10 Go) au début (essai compris) et au changement d'offre ; un quota posé à la main par l'admin plus élevé est conservé (le plus grand des deux) ; à la fin : quota à 0 et **sauvegardes conservées 30 jours** puis effacées (§F19) ; une nouvelle souscription dans les 30 jours annule l'effacement |
| `LLM_CREDITS` | `llm.credits` | crée le **lot** de crédits ; retire le restant au remboursement ; gèle / dégèle / débite au litige (§20.4 du routeur) |

**Changement d'offre** : `onSubscriptionChanged` est appelé sur **l'union** des fulfillments de l'ancien et du
nouveau produit ; chacun compare les deux. De l'offre 3 à l'offre 2 : `ROLE` retire `LLM_ROUTER` et garde
`CUSTOMER`, `LLM_ALLOWANCE` clôt la période de crédits inclus (le produit d'arrivée ne l'a pas). De 2 à 3 :
`ROLE` ajoute `LLM_ROUTER`, `LLM_ALLOWANCE` ouvre une période.

Les fulfillments sont des beans Spring découverts par leur `code()` ; un produit qui cite un code inconnu est
refusé à l'enregistrement. Une exception dans un fulfillment annule la transaction : l'événement est marqué
`FAILED` (le prestataire le renverra) et les admins sont alertés.

## F4. Droits et rôles gérés

**Droit** (`entitlement`) : « ce compte a ce rôle, pour cette raison, jusqu'à quand ».

| Source | Créé par | Fin |
|---|---|---|
| `SUBSCRIPTION` | fulfillment `ROLE` à `onTrialStarted` ou `onSubscriptionStarted` (un droit par rôle accordé) | `onSubscriptionEnded` (résiliation effective, fin de grâce d'un impayé) |
| `ADMIN` | `POST /admin/users/{id}/entitlements {productCode, validUntil?, reason}` — le produit (vendable ou non) dit quel rôle et, pour l'IA, quelle offre ; pour **offrir l'IA sans paiement**, l'écran admin passe par l'action combinée du routeur (§9.6 du routeur) | `valid_until`, retrait manuel |

**Rôles gérés** (`managed_role`) : un rôle géré est présent dans `app_user.roles` **si et seulement si** au moins
un droit actif le porte. `RoleSync.sync(userId)` est le seul code qui l'ajoute ou le retire (à chaque création,
fin ou retrait de droit, et par une tâche quotidienne pour les `valid_until`). `PUT /admin/users/{id}/roles`
refuse un rôle géré (`400`, « passer par les droits »).

**Politique au retrait**, propre à chaque rôle (`managed_role.on_removal`) :

| Rôle | Géré depuis | Au retrait |
|---|---|---|
| `LLM_ROUTER` | V1 (`V4`) | `KEEP_DEVICES` : les appareils restent connectés (OCR, sauvegarde) ; les clés `alx_` sont refusées tant que le rôle manque (§9.5 du routeur) |
| `CUSTOMER` | V1 (`V4`) | `REVOKE_DEVICES` : comportement actuel (`revokeAllForUser(…, "ROLES_CHANGED")`), l'OCR et MCP sont réellement perdus |

**Reprise de l'existant** : la migration qui rend `CUSTOMER` géré crée, pour chaque compte qui l'a déjà, un droit
`ADMIN` sans échéance (motif « historique », produit `cabinet-historique` non vendable) : `RoleSync` ne leur retire
rien. L'admin pourra ensuite les inviter à souscrire et clore ce droit.

Les rôles non gérés (`USER`, `ADMIN`, `FREEBIE`, `BACKUP_BETA`) restent posés à la main comme aujourd'hui.
`FREEBIE` (accès gratuit accordé à la main) coexiste avec l'essai ; il pourra être remplacé plus tard par des
droits `ADMIN` à échéance.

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

- `POST /account/billing/checkout {priceId, trial?}` sur un prix récurrent → page de souscription du prestataire.
  Refusé si le compte a déjà un abonnement vivant dans la **même famille** (`ALREADY_SUBSCRIBED` : il faut changer
  d'offre).
- **Au plus un abonnement vivant par famille** chez le prestataire ; offres 2 et 3 = famille `BASE`.
- Événements : `SUBSCRIPTION_ACTIVATED` → `ACTIVE`, `onSubscriptionStarted` (droits, période), facture ;
  `RENEWED` (échéance payée) → `onSubscriptionRenewed`, facture de la période ; `PAST_DUE` → grâce
  (`billing.subscription.grace-period`, couvre toute la série de relances automatiques du prestataire), e-mail ;
  les droits sont conservés pendant la grâce ; au-delà ou `CANCELED` effectif → `onSubscriptionEnded`.
- **Résilier** : en fin de période (`cancel_at_period_end`) depuis l'espace client du prestataire
  (`POST /account/billing/portal`) ou par l'admin.
- Changement de tarif d'un produit : nouveau prix ; les abonnés restent sur l'ancien jusqu'à
  `POST /admin/billing/products/{id}/migrate-subscribers {toPriceId, effective: NEXT_PERIOD}`, précédé d'un e-mail.

### F6.1 Essai gratuit (offre 1)

- **Option d'essai** de l'offre 2 ou de l'offre 3, **au choix du client** sur la page de vente : même checkout,
  `trial = true`, durée = `billing_price.trial_days` (30).
- **Carte demandée dès le début** (`trial_requires_payment_method`) : le client enregistre un moyen de paiement sans
  être débité ; à la fin de l'essai le prestataire **prélève automatiquement** la première échéance. *(Mise en
  œuvre chez Stripe en phase 8 : Checkout en mode abonnement avec `trial_period_days` et collecte du moyen de
  paiement obligatoire ; le `FakeProvider` simule l'enregistrement de la carte dès la phase 5.)*
- **Un seul essai par cabinet** : table `trial_usage` unique par **SIREN** (profil de facturation) et par
  famille ; un nouveau compte avec le même SIREN reçoit `TRIAL_ALREADY_USED` (souscription possible, sans
  essai). Le profil de facturation est donc exigé **avant** l'essai.
- Pendant l'essai : abonnement `TRIALING`, `onTrialStarted` → droits de l'offre choisie (`CUSTOMER`, et
  `LLM_ROUTER` pour l'offre 3) ; pour l'offre 3, crédits inclus de l'**offre IA d'essai** (`config.trial_llm_plan`,
  budget réduit fixé par l'admin : l'essai vous coûte de vrais tokens) ; recharges possibles.
- **Pas de facture** pendant l'essai (rien n'est vendu ; le prestataire peut produire un document à 0 €, ignoré).
- Rappel : e-mail `BILLING_TRIAL_ENDING` à J − `billing.trial.reminder-days` (7) par notre propre tâche (le
  prestataire ne prévient que 3 jours avant).
- Fin de l'essai : paiement réussi → `SUBSCRIPTION_ACTIVATED` (droits conservés, période payée, **première
  facture**, e-mail `BILLING_TRIAL_CONVERTED`) ; échec → `PAST_DUE` et grâce comme une échéance ; résiliation
  pendant l'essai → fin des droits à la date de fin d'essai, aucun débit.
- Changer d'offre pendant l'essai (2 ↔ 3) : immédiat, sans prorata (rien n'est payé), l'essai continue jusqu'à sa
  date initiale.

### F6.2 Changer de niveau (offres 2 ↔ 3)

- `POST /account/billing/subscriptions/{id}/change {priceId}` → `{effective: "NOW" | "PERIOD_END", at}`.
- **Montée** (2 → 3, `tier` supérieur) : **immédiate**, le prestataire facture le complément **au prorata** et
  l'encaisse tout de suite ; à la confirmation, `onSubscriptionChanged` (ajout de `LLM_ROUTER`, période de crédits
  inclus) et **facture de la régularisation**, dont les lignes reprennent les montants calculés par le
  prestataire, **contrôlés** contre nos prix (écart → `BILLING_ADMIN_PAYMENT_ANOMALY`).
- **Descente** (3 → 2) : **en fin de période** (changement programmé : `pending_price_id`, `pending_change_at`) ;
  aucun crédit au prorata (évite un solde négatif chez le prestataire et un avoir de prorata) ; le client garde
  l'IA jusqu'à la fin de la période payée ; à l'échéance, `onSubscriptionChanged` (retrait de `LLM_ROUTER` sans
  déconnexion, clôture de la période) puis facture de la nouvelle offre.
- `DELETE /account/billing/subscriptions/{id}/pending-change` annule une descente programmée.

### F6.3 Paiements récurrents : cas à gérer

| Cas | Traitement |
|---|---|
| Authentification forte demandée sur une échéance (3-D Secure) | événement `PAYMENT_ACTION_REQUIRED` → e-mail `BILLING_PAYMENT_ACTION_REQUIRED` avec le lien de validation hébergé par le prestataire ; l'abonnement reste en grâce |
| Prélèvement SEPA (confirmé après plusieurs jours) | événement `PAYMENT_PROCESSING` : droits conservés, **pas de facture** ; facture à `RENEWED` (paiement confirmé) ; rejet → `PAST_DUE` |
| Carte expirée ou refusée | relances automatiques du prestataire pendant la grâce ; e-mails `BILLING_PAYMENT_FAILED` ; mise à jour de la carte par le portail |
| Essai sans moyen de paiement valide à son terme | abonnement terminé à la date de fin d'essai (réglage du prestataire), droits retirés |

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
| `createSubscriptionCheckout(user, price, trial)` | page de souscription ; avec essai : durée `trial_days`, moyen de paiement obligatoire si `trial_requires_payment_method` |
| `changeSubscription(subscription, price)` | montée immédiate avec prorata encaissé tout de suite |
| `scheduleSubscriptionChange(subscription, price, at)` / `cancelScheduledChange(subscription)` | descente programmée en fin de période |
| `cancelSubscription(subscription, atPeriodEnd)` | résiliation (admin) |
| `createPortalSession(user)` | moyens de paiement, résiliation (historique des factures du prestataire masqué) |
| `refund(payment, amountCents)` | remboursement |
| `fetchEvent(eventId)` | relecture d'un événement (rejeu admin) |
| `checkPrice(externalPriceRef)` | montant **TTC** encaissé, devise, intervalle, prix actif (contrôle admin ; le prix chez le prestataire est le montant prélevé TVA comprise, Stripe Tax n'est pas utilisé ; l'essai est posé par le checkout) |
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
| `TRIAL_STARTED` (fin d'essai) | §F6.1 : `TRIALING`, `onTrialStarted` |
| `SUBSCRIPTION_ACTIVATED` / `RENEWED (période, montant)` / `CHANGED (lignes au prorata)` / `PAST_DUE` / `CANCELED` | §F6, §F6.2 |
| `PAYMENT_ACTION_REQUIRED (lien)` / `PAYMENT_PROCESSING` | §F6.3 |
| fin d'essai imminente (prestataire) | ignoré : notre propre rappel à J − 7 |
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
payée (y compris la première, à la fin d'un essai) → facture acquittée de la période ; montée de niveau →
facture de la régularisation au prorata ; jamais pendant un essai ni pour un paiement SEPA non confirmé ; remboursement ou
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
Bibliothèque : **Apache PDFBox 3.0.5** seule (Apache 2.0, ~3,9 Mo, police Liberation Sans intégrée, profil sRGB du
JDK) avec le XML CII écrit par `FacturX` ; Mustangproject, envisagé d'abord, a été écarté (FOP, Batik, Saxon et
Jackson 2 : trop lourd pour le conteneur de 512 Mo). XML contrôlé en test (bien formé, totaux, mentions) ; la
validation par le validateur officiel EN 16931 (Schematron) reste à brancher en CI.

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
| `billing.subscription.grace-period` | 14 j (couvre les relances du prestataire) | 0–30 j |
| `billing.trial.reminder-days` | 7 | 1–30 |
| `billing.event-payload-retention` | 13 mois | ≥ 6 mois |

Les actions sensibles (identité du vendeur, prix, remboursements, avoirs, droits accordés à la main, identifiants
de la plateforme) exigent une **re-vérification par code TOTP** et préviennent tous les admins (double
authentification des admins : [`CONCEPTION-admin-otp.md`](CONCEPTION-admin-otp.md), §A5). Toute écriture est tracée dans `admin_event`.

## F14. E-mails

Client : `BILLING_ORDER_PAID` (avec lien vers la facture), `BILLING_PAYMENT_FAILED`, `BILLING_PAYMENT_ACTION_REQUIRED`,
`BILLING_TRIAL_STARTED`, `BILLING_TRIAL_ENDING`, `BILLING_TRIAL_CONVERTED`, `BILLING_SUBSCRIPTION_STARTED`,
`BILLING_PLAN_CHANGE_SCHEDULED`,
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
| `GET /billing/catalog` (**public**, sans session) | page de vente : offres vendables, prix HT / TTC, essai, niveau, ce que comprend chaque offre |
| `GET /account/billing/products` | même catalogue avec `eligible` et la raison pour ce compte |
| `POST /account/billing/checkout {priceId, trial?}` | commande ou souscription (avec ou sans essai) → page de paiement |
| `GET /account/billing/orders`, `GET /account/billing/orders/{id}` | commandes, état, facture |
| `GET /account/billing/subscriptions` | abonnements (produit, état, période, résiliation prévue) |
| `POST /account/billing/subscriptions/{id}/change {priceId}` | changer de niveau : montée immédiate, descente en fin de période |
| `DELETE /account/billing/subscriptions/{id}/pending-change` | annuler une descente programmée |
| `POST /account/billing/portal` | espace client du prestataire (carte, résiliation) |
| `GET /account/billing/invoices`, `GET /account/billing/invoices/{id}.pdf` | factures et avoirs (titulaire uniquement) |
| `GET /account/billing/entitlements` | droits du compte (rôle, source, échéance) |

**Public** : `POST /payments/webhook/{provider}` (signé) ; `GET /billing/catalog`.

**Admin** (rôle `ADMIN`, session vérifiée par TOTP + CSRF ; **⚿** = re-vérification TOTP de moins de 5 min)

| Domaine | Lecture | Écriture |
|---|---|---|
| Produits et prix | catalogue complet, abonnés par prix | création ⚿, modification ⚿, prix ⚿, contrôle chez le prestataire, migration des abonnés ⚿ |
| Droits d'un compte | `GET /admin/users/{id}/entitlements` | `POST` (accès manuel ⚿), `DELETE …/{entitlementId}` (accès manuel seulement) |
| Abonnements | `GET /admin/billing/subscriptions?status&product&userId` (dont essais en cours et fins d'essai à venir), `GET /admin/users/{id}/subscriptions` | `POST …/{id}/cancel {atPeriodEnd}` ⚿, `POST …/{id}/extend-trial {days}` ⚿ |
| Essais | `GET /admin/billing/trials?siren` (essais consommés) | `DELETE /admin/billing/trials/{id}` ⚿ (autoriser un nouvel essai, motif obligatoire) |
| Commandes | `GET /admin/billing/orders?status&from&to&userId`, détail avec événements | `POST …/{id}/refund` ⚿, `POST …/{id}/sync` (relit l'état chez le prestataire) |
| Factures et avoirs | `GET /admin/billing/invoices?from&to&kind&userId`, détail, PDF, `GET …/export`, `GET …/sequence-check` | **aucune modification** ; `POST …/{id}/credit-note` ⚿, `POST …/{id}/einvoice/retry` |
| Vendeur | versions | nouvelle version ⚿, spécimen |
| Plateforme de facturation électronique | configuration (sans secret), état, dernier test | création, identifiants ⚿, test, activation ⚿ |
| Événements de paiement | `GET /admin/billing/events?status&type&from&to`, détail | `POST …/{provider}/{id}/replay` |
| Prestataire | `POST /admin/billing/provider/test` (`healthCheck`) | — |
| Tableau de bord | `GET /admin/billing/dashboard` (chiffre d'affaires HT par produit, abonnés actifs par produit, impayés, litiges, produits constatés d'avance) | — |
| Réglages | `GET /admin/settings` | `PATCH /admin/settings` |
| Journal | `GET /admin/events?from&to&target` | — |

**Écrans du site** (stories frontend) : **page de vente publique** (les 4 offres, choix de l'essai sur 2 ou 3),
« Abonnements et achats » (souscription, essai en cours et date de fin, changement de niveau, descente programmée,
retour de paiement, portail), « Factures », profil de facturation (existant, obligatoire avant achat) ; côté
admin : produits et prix, comptes (onglets droits, abonnements, commandes), commandes, factures, événements,
vendeur, facturation électronique, tableau de bord, réglages.

## F16. Tables

Migration **`V2`** (phase A, double authentification) : `admin_event` ; **`V3`** (lot 1 du routeur) : `app_setting`. Migration **`V4`**
(lot 2 : le catalogue et les droits sont nécessaires avant le paiement, pour les accès accordés par l'admin) :
`billing_product`, `billing_price`, `managed_role`, `entitlement`, rôle `LLM_ROUTER`. Migration **`V6`** (lot 5) :
tout le reste.

```sql
-- ===== V4 : catalogue, droits (admin_event et app_setting : V3, voir plus bas) =====

ALTER TABLE app_user DROP CONSTRAINT app_user_roles_known;
ALTER TABLE app_user ADD CONSTRAINT app_user_roles_known
    CHECK (roles <@ ARRAY['USER', 'ADMIN', 'CUSTOMER', 'FREEBIE', 'BACKUP_BETA', 'LLM_ROUTER']);

CREATE TABLE billing_product (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE CHECK (code ~ '^[a-z0-9][a-z0-9-]{1,63}$'),
    display_name text NOT NULL,
    description text,
    kind text NOT NULL CHECK (kind IN ('SUBSCRIPTION', 'ONE_OFF')),
    family text NOT NULL,                        -- BASE, LLM_CREDITS…
    tier integer NOT NULL DEFAULT 1,             -- rang dans la famille (montée / descente)
    fulfillments text[] NOT NULL CHECK (cardinality(fulfillments) > 0),
    grants_roles text[] NOT NULL DEFAULT '{}',   -- non vide ssi 'ROLE' ∈ fulfillments
    config jsonb NOT NULL DEFAULT '{}'::jsonb,   -- validé par les fulfillments
    eligible_roles text[] NOT NULL DEFAULT '{}',
    purchasable boolean NOT NULL DEFAULT false,
    active boolean NOT NULL DEFAULT false,
    sort_order integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (('ROLE' = ANY (fulfillments)) = (cardinality(grants_roles) > 0))
);

CREATE TABLE billing_price (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    product_id uuid NOT NULL REFERENCES billing_product(id),
    amount_ht_cents integer NOT NULL CHECK (amount_ht_cents >= 0),
    vat_rate_bp integer NOT NULL DEFAULT 2000 CHECK (vat_rate_bp BETWEEN 0 AND 10000),
    currency text NOT NULL DEFAULT 'EUR' CHECK (currency = 'EUR'),
    billing_interval text NOT NULL CHECK (billing_interval IN ('NONE', 'MONTH', 'YEAR')),
    external_price_ref text,                     -- price_… chez Stripe (HT, TVA ajoutée)
    trial_days integer NOT NULL DEFAULT 0 CHECK (trial_days BETWEEN 0 AND 365),
    trial_requires_payment_method boolean NOT NULL DEFAULT true,
    active boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (billing_interval <> 'NONE' OR trial_days = 0)
);
CREATE UNIQUE INDEX billing_price_one_active ON billing_price (product_id, billing_interval) WHERE active;
-- un prix référencé par une commande, un abonnement ou une facture n'est plus modifiable (trigger, sauf `active`)

CREATE TABLE managed_role (
    role text PRIMARY KEY,
    on_removal text NOT NULL CHECK (on_removal IN ('KEEP_DEVICES', 'REVOKE_DEVICES'))
);
INSERT INTO managed_role VALUES ('LLM_ROUTER', 'KEEP_DEVICES'), ('CUSTOMER', 'REVOKE_DEVICES');
-- reprise : produit non vendable 'cabinet-historique' (ROLE, {CUSTOMER}) et un droit ADMIN « historique »
-- sans échéance pour chaque compte qui a déjà CUSTOMER (§F4)

CREATE TABLE entitlement (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    role text NOT NULL REFERENCES managed_role(role),
    product_id uuid NOT NULL REFERENCES billing_product(id),    -- dit le rôle et, pour l'IA, l'offre
    source text NOT NULL CHECK (source IN ('SUBSCRIPTION', 'ADMIN')),
    subscription_id uuid,                        -- FK ajoutée en V6
    valid_from timestamptz NOT NULL DEFAULT now(),
    valid_until timestamptz,
    ended_at timestamptz,
    granted_by uuid REFERENCES app_user(id),
    reason text,
    CHECK ((source = 'SUBSCRIPTION') = (subscription_id IS NOT NULL)),
    CHECK ((source = 'ADMIN') = (granted_by IS NOT NULL AND reason IS NOT NULL))
);
CREATE INDEX entitlement_live ON entitlement (user_id) WHERE ended_at IS NULL;

-- ===== V3 (créées avec la configuration du routeur) =====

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

-- ===== V6 : paiement, commandes, abonnements, factures =====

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
    status text NOT NULL CHECK (status IN ('INCOMPLETE', 'TRIALING', 'ACTIVE', 'PAST_DUE', 'CANCELED')),
    trial_end timestamptz,
    current_period_start timestamptz,
    current_period_end timestamptz,
    cancel_at_period_end boolean NOT NULL DEFAULT false,
    pending_price_id uuid REFERENCES billing_price(id),   -- descente programmée (§F6.2)
    pending_change_at timestamptz,
    payment_processing boolean NOT NULL DEFAULT false,    -- SEPA en cours de confirmation
    grace_until timestamptz,
    buyer_snapshot jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX billing_subscription_one_live_per_family
    ON billing_subscription (user_id, family) WHERE status <> 'CANCELED';

ALTER TABLE entitlement ADD FOREIGN KEY (subscription_id) REFERENCES billing_subscription(id);

CREATE TABLE trial_usage (                       -- un essai par cabinet (SIREN) et par famille
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    siren text NOT NULL CHECK (siren ~ '^[0-9]{9}$'),
    family text NOT NULL,
    user_id uuid REFERENCES app_user(id) ON DELETE SET NULL,
    subscription_id uuid REFERENCES billing_subscription(id),
    started_at timestamptz NOT NULL DEFAULT now(),
    reset_by uuid REFERENCES app_user(id),       -- admin qui a autorisé un nouvel essai
    reset_reason text,
    reset_at timestamptz
);
CREATE UNIQUE INDEX trial_usage_one ON trial_usage (siren, family) WHERE reset_at IS NULL;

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
  catalog/      ProductRepository, PriceRepository, CatalogService, CatalogController
                (/billing/catalog public, /account/billing/products avec éligibilité)
  fulfillment/  Fulfillment (interface), FulfillmentRegistry, events (Order, Subscription, Period, DisputeState)
  entitlement/  EntitlementRepository, RoleSync (rôles gérés, politique au retrait), RoleFulfillment ("ROLE"),
                EntitlementExpiryJob
  checkout/     CheckoutService, OrderRepository, OrderController (/account/billing/checkout, /orders)
  subscription/ SubscriptionRepository, SubscriptionService (essai, montée, descente programmée),
                SubscriptionController, TrialPolicy (un essai par SIREN), TrialReminderJob
  payments/     PaymentProvider (port), FakeProvider (+ page de test), PaymentWebhookController,
                PaymentEventProcessor (normalisation, machine à états, idempotence), CustomerSync
  payments/stripe/  StripeProvider (lot 8)
  invoicing/    InvoiceService (émission, numérotation, avoirs), FacturXRenderer, SellerRepository, InvoiceController
  einvoicing/   EInvoicingPlatform (port), EInvoicingService (lot 9)
  admin/        BillingAdminController(s) (actions ⚿ annotées `@SensitiveAdminAction`), AdminEvents
  reporting/    DeferredRevenueSource (interface), BillingDashboard, InvoiceExport
common/
  settings/     AppSettings (réglages typés, bornes, cache), SettingsAdminController
```

Code existant à modifier : `SecurityConfig` (`/payments/webhook/**` et `/billing/catalog` publics, le webhook hors
CSRF), `AdminService.setRoles`
(refuse les rôles gérés ; le retrait par `RoleSync` applique `on_removal`), `AccountService` (suppression : résilier,
anonymiser), `AccountController.PUT /account/billing` (file `CustomerSync`), `Outbox` / `MailTemplates`
(modèles `BILLING_*`), `RetentionJob` (payload des événements).

## F18. Tests

- **Catalogue** : `config` refusée par le fulfillment concerné ; prix utilisé non modifiable ; un seul prix actif
  par intervalle ; catalogue filtré par `eligible_roles`.
- **Droits** : accès manuel → rôle posé ; fin du dernier droit → rôle retiré ; `KEEP_DEVICES` → aucun appareil
  déconnecté ; `REVOKE_DEVICES` → appareils déconnectés (retrait de `CUSTOMER`) ;
  `PUT …/roles` avec un rôle géré → 400 ; expiration `valid_until` par la tâche quotidienne.
- **Commande** (avec `FakeProvider`) : circuit complet (checkout → événement signé → fulfillment → facture) ;
  retour navigateur sans événement → rien ; signature fausse → 400 sans écriture ; rejeu → sans effet ; désordre ;
  montant différent → anomalie ; paiement différé ; expiration ; remboursement partiel / total ; litige ;
  exception dans un fulfillment → transaction annulée, événement `FAILED`, alerte.
- **Abonnement** : activation (droits + facture), renouvellement (facture de période), impayé → grâce → fin,
  deuxième souscription dans la même famille refusée, `livemode` incohérent ignoré.
- **Essai** : offre 2 et offre 3 au choix ; droits et crédits d'essai pendant 30 jours, aucune facture ; rappel à
  J − 7 ; conversion automatique → première facture ; échec à la conversion → grâce ; résiliation pendant l'essai
  → aucun débit, fin des droits à la date prévue ; second essai pour le même SIREN refusé (`TRIAL_ALREADY_USED`),
  même avec un autre compte ; profil de facturation exigé avant l'essai ; changement 2 ↔ 3 pendant l'essai.
- **Niveaux** : montée 2 → 3 immédiate (prorata contrôlé, facture de régularisation, `LLM_ROUTER` ajouté) ;
  descente 3 → 2 programmée en fin de période (IA conservée jusque-là, puis retrait sans déconnexion), annulation de
  la descente ; `onSubscriptionChanged` appelé sur l'union des fulfillments.
- **Récurrent** : `PAYMENT_ACTION_REQUIRED` → e-mail avec lien ; SEPA en cours → droits conservés, pas de facture,
  facture à la confirmation ; rejet SEPA → `PAST_DUE`.
- **Catalogue public** : accessible sans session, ne montre que les produits actifs et vendables, aucune donnée
  interne (référence de prix chez le prestataire, config des fulfillments).
- **Reprise `CUSTOMER`** : après migration, chaque `CUSTOMER` existant garde son rôle (droit « historique »).
- **Factures** : numérotation sans trou sous concurrence et après une transaction annulée ; mentions ; régimes de
  TVA ; XML Factur-X valide (validateur EN 16931) ; immuabilité ; PDF au seul titulaire ; spécimen non numéroté.
- **Admin** : chaque route sécurisée (401 / 403 / CSRF), actions ⚿ refusées sans confirmation, `admin_event`
  écrit, secrets jamais relus.
- **Suppression de compte** : abonnements résiliés chez le prestataire, lignes comptables anonymisées, factures
  intactes.

## F19. Paramétrage de la page de vente (données, pas de code)

| Produit | `kind` / famille / `tier` | `fulfillments` / `grants_roles` | `config` | `eligible_roles` | Prix |
|---|---|---|---|---|---|
| `cabinet-byok` | `SUBSCRIPTION` / `BASE` / 1 | `{ROLE, BACKUP_QUOTA}` / `{CUSTOMER}` | `{"backup_quota_bytes": 10000000000}` | `{USER}` | mensuel, `trial_days = 30` |
| `cabinet-ia-essentiel` | `SUBSCRIPTION` / `BASE` / 2 | `{ROLE, BACKUP_QUOTA, LLM_ALLOWANCE}` / `{CUSTOMER, LLM_ROUTER}` | `{"backup_quota_bytes": 10000000000, "llm_plan": "essentiel", "trial_llm_plan": "essai"}` | `{USER}` | mensuel, `trial_days = 30` |
| `credits-ia-…` | `ONE_OFF` / `LLM_CREDITS` | `{LLM_CREDITS}` | `{"credits_micro_eur": …, "validity_days": 365}` | `{LLM_ROUTER}` | ponctuel |
| `cabinet-historique` | `SUBSCRIPTION` / `BASE` / 1, non vendable | `{ROLE}` / `{CUSTOMER}` | — | — | — (reprise de l'existant ; quota de sauvegarde inchangé) |

**Offre 2 = OCR, MCP et sauvegarde** ; l'offre 3 y ajoute l'IA.

Offres IA (routeur, §9.1) :
- `essentiel` : **20 € de crédits IA inclus par mois** (20 000 000 micro-euros, période mensuelle de l'abonnement)
  pour l'offre 3 ;
- `essai` : **5 € (5 000 000 micro-euros) pour toute la durée de l'essai** de l'offre 3 (une seule période de
  30 jours, pas 5 € par mois) ; épuisés, le client peut acheter une recharge ou attendre la conversion.

Tout est saisi par l'admin (§F13) ; les prix Stripe correspondants sont créés en phase 8 et contrôlés par
`checkPrice`.

**Sauvegarde dans l'offre** : **10 Go** (10 × 10⁹ octets) pour chacune des deux offres, essai compris. La
ressource OAuth de la sauvegarde (`https://api.alex-app.fr/backup`, aujourd'hui réservée à `BACKUP_BETA`) s'ouvre au
rôle `CUSTOMER` (`alex.oauth.resources` : `roles: [BACKUP_BETA, CUSTOMER]`), ce qui **termine la bêta fermée** pour
les abonnés.

**Fin d'abonnement : conservation 30 jours** (`backup.retention-after-end`, réglage `app_setting`, 30 j) :
1. `onSubscriptionEnded` (résiliation effective, fin de grâce d'un impayé, essai résilié) : `CUSTOMER` retiré
   (appareils déconnectés, `REVOKE_DEVICES`), quota remis à 0 (plus aucun envoi), et ligne
   `backup_retention (user_id, ended_at, purge_after = ended_at + 30 j)`. Les sauvegardes restent intactes.
2. E-mails : `BACKUP_RETENTION_STARTED` à la fin (date d'effacement, comment se réabonner) et
   `BACKUP_RETENTION_ENDING` à J − 7.
3. **Réabonnement avant `purge_after`** : `onSubscriptionStarted` annule la ligne, rétablit le quota ; l'appareil
   se reconnecte et retrouve ses sauvegardes.
4. À `purge_after` : effacement de toutes les sauvegardes du compte par le mécanisme existant de la suppression de
   compte (file `backup_purge` des préfixes S3 et suppression des lignes, `BackupPurge`), étendu par une méthode
   `purgeAccountBackups(userId)` qui **garde le compte** ; e-mail `BACKUP_ERASED`.
5. Suppression du compte pendant les 30 jours : effacement immédiat (comportement actuel, BACKUP-SPEC.md §10).

Un compte qui a encore `CUSTOMER` par un autre droit (accès admin, reprise « historique ») n'entre pas en
conservation. À écrire dans les CGV : 10 Go par offre, conservation 30 jours après la fin de l'abonnement, puis
effacement définitif.

Table (module `backup`, migration `V6`) :

```sql
CREATE TABLE backup_retention (
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    ended_at timestamptz NOT NULL,
    purge_after timestamptz NOT NULL,
    reminder_sent_at timestamptz,
    CHECK (purge_after > ended_at)
);
```
