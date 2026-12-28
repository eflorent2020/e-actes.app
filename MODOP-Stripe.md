# MODOP Stripe — alex-app.fr

Mode opératoire des paiements : le site en production branché sur le compte Stripe de **test**, la bascule
vers le compte Stripe de **production** (live), la modification d'un prix, et une piste d'alignement automatique
du catalogue Stripe sur la base. Le détail technique de chaque réglage est dans `DEPLOY.md` (section Stripe) ;
les règles de facturation dans `backend/CONCEPTION-facturation.md`.

Repères :

| | Test (actuel) | Production (live) |
| --- | --- | --- |
| Compte Stripe | « environnement de test EI Isabelle Rostaing-Tayard Avocat » (`acct_1UrO3tC1jy6aMT24`) | compte live de l'EI |
| Version d'API | `2026-12-16.endive` (`StripeProvider.API_VERSION`) | la même, imposée au webhook |
| Clé | `sk_test_…` (à remplacer par une clé restreinte `rk_test_…`) | clé **restreinte** `rk_live_…` |
| `ALEX_PAYMENT_MODE` | `test` | `live` |
| Cartes acceptées | cartes de test Stripe uniquement (`4242…`) | vraies cartes, vrais prélèvements |

Serveur : `poney.pianoml.org`, pile `/opt/alex/alex_app`, secrets dans `/opt/alex/alex_app/.env` (chmod 600, jamais
commité). Base : schéma `alex` de l'instance Postgres de mcp (`docker exec -i alex_mcp-db-1 psql -U legi -d legi`).

---

## 1. Le site en production avec le compte Stripe de test

État visé : www.alex-app.fr ouvre les souscriptions (`GET /api/billing/status` → `{"paymentsOpen":true}`), mais
Stripe est en mode test : seules les cartes de test passent, aucun argent ne circule.

> **En attente** (28/12/2026) : la release 1.15.0 est en production avec les paiements désactivés. Le
> branchement du compte de test sur la base de production attend la décision sur la cohabitation test / live
> (§5) : sans elle, les achats de test produisent des factures légales à purger (§1.4, §2.6). Le webhook de test
> vers la production existe déjà (`we_1Urm7cC1jy6aMT24CcH03JTM`, secret consultable dans Stripe → Webhooks).

### 1.1 Objets Stripe (compte de test)

| Objet | Identifiant | Rôle |
| --- | --- | --- |
| Prix `cabinet-byok` | `price_1UrlYPC1jy6aMT24XcItFjwJ` | 22,80 € TTC / mois |
| Prix `cabinet-ia-essentiel` | `price_1UrlYPC1jy6aMT24JsngQSPU` | 58,80 € TTC / mois |
| Prix `credits-ia-50` | `price_1UrlYQC1jy6aMT24YNpThY5f` | 60,00 € TTC, paiement unique |
| Portail client | `bpc_1UrljfC1jy6aMT24r1I87az1` | carte, résiliation en fin de période, historique Stripe masqué |
| Webhook | `https://api.alex-app.fr/payments/webhook/stripe`, version `2026-12-16.endive` | événements de `StripeEvents.REQUIRED` |

Les produits Stripe portent l'identifiant du code de notre catalogue (`cabinet-byok`…) ; chaque prix porte en
métadonnées `code`, `amount_ht_cents`, `vat_rate_bp`. Prix TTC, `tax_behavior=inclusive`, sans Stripe Tax.

### 1.2 `.env` du serveur (mode test)

```
ALEX_PAYMENT_PROVIDER=stripe
ALEX_PAYMENT_MODE=test
ALEX_PAYMENT_SECRET_KEY=sk_test_…            # clé du compte de test
ALEX_PAYMENT_WEBHOOK_SECRET=whsec_…          # secret de signature du webhook de test
ALEX_STRIPE_PORTAL_CONFIGURATION=bpc_1UrljfC1jy6aMT24r1I87az1
# ALEX_STRIPE_PAYMENT_METHODS=card,sepa_debit   (valeur par défaut)
# ALEX_STRIPE_TERMS_CONSENT=false               (true une fois l'URL des CGUV renseignée dans Stripe)
```

Puis `cd /opt/alex/alex_app && docker compose up -d api`. L'API refuse de démarrer si la clé et le mode ne
concordent pas (`sk_test_`/`rk_test_` ↔ `test`).

### 1.3 Catalogue de la base

Chaque prix actif référence son prix Stripe :

```sql
UPDATE alex.billing_price pr SET external_price_ref = v.ref
FROM alex.billing_product p, (VALUES
  ('cabinet-byok',         'price_1UrlYPC1jy6aMT24XcItFjwJ'),
  ('cabinet-ia-essentiel', 'price_1UrlYPC1jy6aMT24JsngQSPU'),
  ('credits-ia-50',        'price_1UrlYQC1jy6aMT24YNpThY5f')) AS v(code, ref)
WHERE p.id = pr.product_id AND p.code = v.code AND pr.active;
```

### 1.4 Ce qu'il faut savoir en mode test

- **Les factures émises sont de vraies factures de la base** : numérotées dans la série légale (`F2026-…`,
  `F2027-…`) et **immuables** (trigger `invoice_immutable`). Elles devront être purgées avant l'ouverture réelle
  (§2.6). Aucune plateforme de facturation électronique n'est active : rien n'est transmis.
- Les e-mails partent pour de vrai (Resend) vers les adresses des comptes utilisés.
- Les clients Stripe créés (`cus_…` de test) sont mémorisés dans `alex.payment_customer` : à purger aussi (§2.6),
  sinon le compte live ne les connaîtra pas.
- Cartes de test : `4242 4242 4242 4242` (payé), `4000 0027 6000 3184` (3-D Secure), `4000 0000 0000 0341` (refusée
  après enregistrement) ; IBAN de test SEPA : `FR1420041010050500013M02606` (paiement confirmé en différé).

### 1.5 Vérifications

1. `curl -s https://www.alex-app.fr/api/billing/status` → `{"paymentsOpen":true}`.
2. Administration (second facteur) : `POST /api/admin/billing/provider/test` → `ok: true` (clé valide, webhook
   déclaré, activé, bonne version, aucun événement manquant) ; `POST /api/admin/billing/prices/{id}/check` pour
   chacun des trois prix.
3. Un parcours complet avec un compte réel et la carte `4242…` : page Stripe « Environnement de test », retour sur
   `/compte/abonnement`, offre active, facture, e-mail avec le lien des CGUV.
4. Dans Stripe (Développeurs → Webhooks) : les livraisons en `200`.

---

## 2. Bascule du compte de test vers la production (live)

À faire **une seule fois**, à l'ouverture commerciale. Durée : une heure environ, paiements fermés pendant
l'opération.

### 2.1 Prérequis du compte live

- Compte Stripe activé : identité de l'EI, SIREN, IBAN de versement, vérification terminée.
- **Paramètres publics** (Paramètres → Entreprise → Informations publiques) : nom affiché « ALEX-APP.FR », libellé
  bancaire `ALEX-APP.FR`, e-mail `support@alex-app.fr`, téléphone du cabinet, URL des conditions
  `https://www.alex-app.fr/conditions-generales`, URL de confidentialité `https://www.alex-app.fr/confidentialite`.
- **Moyens de paiement** : carte et prélèvement SEPA activés (le reste peut rester activé : le checkout n'offre
  que `ALEX_STRIPE_PAYMENT_METHODS`).
- **E-mails clients de Stripe désactivés** : reçus de paiement et de remboursement, e-mails de factures (alex-app.fr
  émet les siennes).
- **Relances** (Revenue recovery) : Smart Retries dans le délai de grâce de 14 jours, « annuler l'abonnement »
  après la dernière tentative ; e-mails 3-D Secure de Stripe désactivés.
- Version d'API par défaut du compte : `2026-12-16.endive` (Workbench → Overview), ou plus récente de la même
  famille.

### 2.2 Objets Stripe live

À créer dans le compte live, à l'identique du test (§1.1) : trois produits (identifiants `cabinet-byok`,
`cabinet-ia-essentiel`, `credits-ia-50`), trois prix TTC `inclusive`, le portail client, puis le webhook :

- URL `https://api.alex-app.fr/payments/webhook/stripe`, **version `2026-12-16.endive`** ;
- événements : `checkout.session.completed`, `checkout.session.expired`,
  `checkout.session.async_payment_succeeded`, `checkout.session.async_payment_failed`,
  `customer.subscription.created`, `customer.subscription.updated`, `customer.subscription.deleted`,
  `invoice.paid`, `invoice.payment_failed`, `invoice.payment_action_required`, `charge.refunded`,
  `charge.dispute.created`, `charge.dispute.closed`, `payment_intent.processing`.

Noter les trois `price_…`, le `bpc_…` et le `whsec_…` live.

### 2.3 Clé restreinte live

Développeurs → Clés API → Créer une clé restreinte, `rk_live_…`, avec **écriture** : Customers, Checkout Sessions,
Subscriptions, Subscription schedules, Refunds, Customer portal ; **lecture** : Prices, Events, Webhook endpoints.
Rien d'autre. Elle va directement dans le `.env` du serveur, jamais dans un message ni un ticket.

### 2.4 Fermer les paiements

```
ssh root@poney.pianoml.org
cd /opt/alex/alex_app
sed -i 's/^ALEX_PAYMENT_PROVIDER=.*/ALEX_PAYMENT_PROVIDER=disabled/' .env && docker compose up -d api
```

### 2.5 Sauvegarde de la base

`pg_dump` du schéma `alex` avant toute purge (procédure de sauvegarde de `DEPLOY.md`).

### 2.6 Purge des données de test

Rien de réel n'a été vendu : les commandes, abonnements, factures et clients Stripe de la période de test sont
supprimés, et la numérotation des factures repart de zéro. **Vérifier d'abord** qu'aucun paiement live n'existe
(`SELECT provider, count(*) FROM alex.billing_order GROUP BY 1` et l'historique Stripe live vide).

```sql
BEGIN;
ALTER TABLE alex.invoice DISABLE TRIGGER invoice_immutable;
ALTER TABLE alex.llm_credit_movement DISABLE TRIGGER llm_credit_movement_append_only;
-- l'ordre suit les clés étrangères (V6, V7) ; relire \d+ de chaque table le jour J, une migration a pu en ajouter
DELETE FROM alex.invoice;                                   -- factures et avoirs de test
DELETE FROM alex.invoice_sequence;                          -- la numérotation repart de 1
DELETE FROM alex.llm_credit_movement
  WHERE order_id IS NOT NULL OR lot_id IN (SELECT id FROM alex.llm_credit_lot WHERE source = 'PURCHASE');
DELETE FROM alex.llm_credit_lot WHERE source = 'PURCHASE';  -- crédits achetés en test
DELETE FROM alex.entitlement WHERE subscription_id IS NOT NULL;
DELETE FROM alex.trial_usage;                               -- les SIREN réels pourront refaire un essai
DELETE FROM alex.billing_order;
DELETE FROM alex.billing_subscription;
DELETE FROM alex.payment_event;
DELETE FROM alex.payment_customer WHERE provider = 'STRIPE';
DELETE FROM alex.customer_sync_queue;
ALTER TABLE alex.llm_credit_movement ENABLE TRIGGER llm_credit_movement_append_only;
ALTER TABLE alex.invoice ENABLE TRIGGER invoice_immutable;
COMMIT;
```

Puis, pour les comptes utilisés pendant les tests : retirer les rôles accordés par les achats (`CUSTOMER`,
`LLM_ROUTER`) et les périodes de crédits inclus (`llm_usage_period`, source `SUBSCRIPTION`), ou plus simplement
supprimer ces comptes. Le plus sûr : tester avec des comptes dédiés, supprimés avant la purge.

### 2.7 Catalogue live

Même requête qu'au §1.3 avec les trois `price_…` live.

### 2.8 `.env` live

```
ALEX_PAYMENT_PROVIDER=stripe
ALEX_PAYMENT_MODE=live
ALEX_PAYMENT_SECRET_KEY=rk_live_…
ALEX_PAYMENT_WEBHOOK_SECRET=whsec_…          # celui du webhook live
ALEX_STRIPE_PORTAL_CONFIGURATION=bpc_…       # celui du portail live
ALEX_STRIPE_TERMS_CONSENT=true               # l'URL des CGUV est renseignée (§2.1)
```

`docker compose up -d api`, puis les vérifications du §1.5 (`provider/test`, `prices/check` des trois prix).

### 2.9 Premier paiement réel

Avec une vraie carte : une recharge de crédits (60 €) sur un compte de l'éditeur, vérifier commande, facture
`F2027-000001`, e-mail ; puis la rembourser depuis l'administration (`POST /admin/billing/orders/{id}/refund`) et
vérifier l'avoir. Révoquer enfin les clés de test qui ont circulé (Stripe → Développeurs → Clés API → « Renouveler »).

---

## 3. Modifier un prix

Principe : **un prix n'est jamais modifié, il est remplacé**, chez Stripe (les prix y sont immuables) comme dans
la base (un prix utilisé est figé). Tant qu'aucun client n'est abonné, seules les étapes 1 à 4 et 7 comptent.

1. **Stripe** : sur le produit existant (`cabinet-byok`…), créer un nouveau prix **TTC** (`inclusive`), même
   intervalle, métadonnées `code`, `amount_ht_cents`, `vat_rate_bp`. Noter son `price_…`.
2. **Base** (administration, second facteur) : `POST /admin/billing/products/{productId}/prices` avec
   `{"amountHtCents": …, "vatRateBp": 2000, "billingInterval": "MONTH", "externalPriceRef": "price_…",
   "trialDays": 90, "trialRequiresPaymentMethod": true, "active": false}`.
3. **Contrôle** : `POST /admin/billing/prices/{id}/check` → montant TTC, devise, intervalle identiques.
4. **Bascule** : `PATCH /admin/billing/prices/{ancien}` `{"active": false}`, puis
   `PATCH /admin/billing/prices/{nouveau}` `{"active": true}` (un seul prix actif par produit et intervalle).
   Les nouveaux acheteurs paient le nouveau prix ; la page `/offres` le lit dans le catalogue.
5. **Abonnés existants** : ils gardent l'ancien prix jusqu'à `POST /admin/billing/products/{productId}/migrate-subscribers`
   `{"toPriceId": "<nouveau>", "effective": "NEXT_PERIOD"}`, qui envoie l'e-mail « Nouveau tarif ». Les CGUV
   (art. 5.5) promettent **30 jours de préavis** pour une hausse : le code ne l'impose pas, l'opérateur lance la
   migration au moins 30 jours avant l'échéance visée (sinon la hausse ne s'applique qu'à l'échéance suivante).
   Une baisse peut s'appliquer sans délai.
6. **Stripe** : archiver l'ancien prix une fois plus aucun abonnement dessus.
7. **Textes du site** :
   - `frontend/src/app/content/offres.ts` (`CATALOG_SNAPSHOT`, la copie pré-rendue affichée avant le chargement
     du catalogue) ;
   - les CGUV (`frontend/src/content/conditions-generales.md`, art. 3.2, tableau des prix) : nouvelle version
     datée, `version:` du frontmatter, `BillingTerms.VERSION` (backend) et `TERMS_VERSION` (frontend), tous trois
     identiques (les tests le vérifient) ; une modification substantielle est notifiée 30 jours avant (art. 14) ;
   - la page `/offres` (FAQ) et les ressources qui citent un prix.

---

## 4. Piste : aligner automatiquement les produits Stripe sur la base

Aujourd'hui le catalogue de la base est la référence pour le site et les factures, mais les produits et prix
Stripe sont créés à la main et reliés par `external_price_ref` ; `prices/check` détecte un écart sans le corriger.
Proposition : faire de la base la **seule source**, Stripe en étant le reflet.

### 4.1 Comportement visé

- **Création d'un produit** (`POST /admin/billing/products`) : l'API crée le produit Stripe d'identifiant
  `code`, nom `displayName`, métadonnées `code`.
- **Création d'un prix** (`POST …/prices`, sans `externalPriceRef`) : l'API crée le prix Stripe (TTC calculé,
  `inclusive`, intervalle, `lookup_key` = `code-interval`, métadonnées HT / TVA) et enregistre son identifiant.
  Un `externalPriceRef` fourni reste possible (reprise d'un prix existant), vérifié comme aujourd'hui.
- **Désactivation d'un prix** : le prix Stripe est archivé (`active=false`) quand plus aucun abonnement ne
  l'utilise ; sinon il reste actif chez Stripe et seule la vente est fermée.
- **Changement de nom d'un produit** : répercuté sur le produit Stripe.
- **Réconciliation** : `POST /admin/billing/catalog/reconcile` compare base et Stripe (produits, prix, montants,
  actifs), corrige ce qui peut l'être côté Stripe et liste le reste ; appelé aussi par `provider/test`.
- **Idempotence** : clé d'idempotence `price-<id>` sur chaque création ; une création Stripe réussie mais non
  enregistrée en base est retrouvée par `lookup_key` au passage suivant.

### 4.2 Conséquences

- La clé restreinte gagne l'**écriture** sur Products et Prices.
- Le passage test → live (§2.2) se réduit à : webhook, portail, clé ; les prix live sont créés par l'API au
  premier `reconcile`.
- Le §3 se réduit aux étapes 2, 4, 5 et 7.
- Les prix existants (créés à la main, métadonnées et identifiants de produit déjà conformes) sont repris tels
  quels.

### 4.3 Travail

Interface `PaymentProvider` : `upsertProduct`, `createPrice`, `archivePrice`, `listCatalog` ; implémentation
Stripe et fausse implémentation ; appels depuis `CatalogService` dans la transaction (avec reprise par
`reconcile` en cas d'échec réseau) ; tests de bout en bout comme `StripeFlowTests`. Estimation : une journée.

---

## 5. Proposition : faire cohabiter test et live dans la même base

Aujourd'hui le mode est un réglage du serveur (`ALEX_PAYMENT_MODE`) et rien en base ne dit si une commande, un
abonnement ou une facture vient du test ou du live : d'où la purge du §2.6, et l'impossibilité de tester en
production après l'ouverture. Proposition : le **mode devient une donnée**, porté par chaque enregistrement de
facturation, et les deux modes fonctionnent en même temps sur le même site.

### 5.1 Principes

1. **Un catalogue, deux références Stripe.** Les produits et prix de la base (codes, montants HT, TVA, essai)
   sont les mêmes en test et en live ; seul l'identifiant chez Stripe diffère. Chaque prix porte
   `external_price_ref_live` et `external_price_ref_test` (les produits Stripe ont le même identifiant, le code,
   dans les deux comptes). `prices/check` contrôle les deux.
2. **Chaque enregistrement porte son mode** : colonne `livemode boolean NOT NULL` sur `billing_order`,
   `billing_subscription`, `invoice`, `payment_event`, `payment_customer` (clé `(user_id, provider, livemode)` :
   un client Stripe de test et un client live pour le même compte), `trial_usage`, `llm_credit_lot`,
   `entitlement`.
3. **Deux numérotations de factures.** Le live garde les séries légales `F` et `AV` (`F2027-000001`,
   continues, sans trou). Le test a ses séries `TF` et `TAV`, numéros préfixés `TEST-` (`TEST-F2027-000001`) ;
   le PDF porte en filigrane « DOCUMENT DE TEST — SANS VALEUR » et l'acheteur « (test) » ; une facture de test
   n'est **jamais transmise** à la plateforme de facturation électronique ni comptée dans les exports
   comptables. Le trigger d'immuabilité reste pour le live ; une facture de test peut être supprimée.
4. **Qui paie en test ?** Les comptes porteurs du rôle `BILLING_TESTER` (attribué par un administrateur).
   Tous les autres paient en live. Le checkout, le portail et le changement d'offre utilisent la clé du mode du
   compte ; un testeur voit le bandeau « Paiements de test » sur `/offres` et `/compte/abonnement`.
5. **Deux webhooks, un par mode** : `…/payments/webhook/stripe` (live) et `…/payments/webhook/stripe-test`
   (test), chacun avec son secret ; un événement n'est accepté que sur l'URL de son mode (`livemode` vérifié,
   comme aujourd'hui).
6. **Les droits de test sont de vrais droits, mais marqués** : un testeur abonné en test a l'offre (rôle,
   sauvegarde, crédits IA) le temps du test ; ils tombent avec l'abonnement de test, ou par la purge.
7. **Purge à la demande** : `POST /admin/billing/test-data/purge` (second facteur) supprime tout ce qui est
   `livemode = false` (commandes, abonnements, factures `TF`/`TAV`, lots de crédits, droits, essais,
   clients Stripe de test) et remet la numérotation de test à zéro. Le live n'est jamais touché.
8. **Tableaux de bord et exports** : filtrés sur `livemode = true` par défaut ; un interrupteur « inclure le
   test » dans l'administration.

### 5.2 Configuration

```
ALEX_PAYMENT_PROVIDER=stripe
ALEX_PAYMENT_SECRET_KEY=rk_live_…           ALEX_PAYMENT_TEST_SECRET_KEY=rk_test_…
ALEX_PAYMENT_WEBHOOK_SECRET=whsec_…         ALEX_PAYMENT_TEST_WEBHOOK_SECRET=whsec_…
ALEX_STRIPE_PORTAL_CONFIGURATION=bpc_…      ALEX_STRIPE_TEST_PORTAL_CONFIGURATION=bpc_…
```

`ALEX_PAYMENT_MODE` disparaît. Sans clé live, seuls les testeurs peuvent payer (`/billing/status` renvoie
`paymentsOpen: false` aux autres) : c'est exactement l'état « site en production branché sur le test » du §1,
sans aucune donnée à purger. L'ouverture commerciale se résume alors à ajouter la clé, le secret et le portail
live (§2.1 à §2.3, §2.7) : **plus de purge**, la série `F` commence à `F2027-000001` avec le premier client réel.

### 5.3 Ce que ça change dans les procédures

- §1 : on branche dès maintenant le compte de test (clé, webhook `stripe-test`, portail, références de test) et
  on donne `BILLING_TESTER` aux comptes de l'éditeur.
- §2 : §2.4 à §2.6 disparaissent ; restent les objets live, la clé restreinte, le `.env` et le premier
  paiement réel.
- §3 : un nouveau prix se teste en production par un testeur (référence de test), avant d'être activé en live.

### 5.4 Travail estimé

| Lot | Contenu | Durée |
| --- | --- | --- |
| Base | migration : `livemode` sur les tables du §5.1, séries `TF`/`TAV`, `external_price_ref_test`, rôle géré `BILLING_TESTER`, trigger d'immuabilité limité au live | ½ jour |
| Prestataire | deux instances `StripeProvider` (test, live), choix par compte, deux webhooks, `provider/test` et `prices/check` sur les deux | ½ jour |
| Facturation | numérotation par mode, filigrane PDF, exclusion de la facturation électronique, e-mails préfixés « [TEST] » | ½ jour |
| Administration | purge des données de test, filtre live / test, attribution du rôle testeur | ½ jour |
| Site | bandeau « Paiements de test » pour les testeurs | 1 heure |
| Vérification | tests (`BillingFlowTests`, `StripeFlowTests` dans les deux modes), parcours de bout en bout en production avec un testeur | ½ jour |

Soit **2 à 3 jours**. Tant qu'il n'est pas fait, le §1 reste possible mais impose la purge du §2.6 avant
l'ouverture.

### 5.5 Alternative plus légère

Garder un seul mode par serveur, mais ajouter seulement `livemode` sur les enregistrements et la série
`TF`/`TAV` quand le serveur est en test (½ à 1 jour). Plus de purge risquée des factures légales, mais pas de
test en production après l'ouverture, et la bascule reste un changement de `.env` avec fermeture des paiements.
