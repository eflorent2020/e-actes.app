# MODOP Stripe — alex-app.fr

Exploitation des paiements Stripe. Test et live cohabitent sur le même site et dans la même base ; le catalogue de
la base est la seule source des produits et prix, Stripe en est le reflet. Réglages détaillés : `DEPLOY.md`
(section Stripe) ; règles de facturation : `backend/CONCEPTION-facturation.md`.

> **État au 28/12/2026** : cohabitation test / live et alignement du catalogue **à développer** (§5). Release
> 1.15.0 en production, paiements fermés. Les procédures ci-dessous décrivent le fonctionnement une fois ces
> lots livrés.

## 1. Repères

| | Test | Live |
| --- | --- | --- |
| Compte Stripe | « environnement de test EI Isabelle Rostaing-Tayard Avocat » (`acct_1UrO3tC1jy6aMT24`) | compte live de l'EI |
| Qui paie | les comptes au rôle `BILLING_TESTER` | tous les autres |
| Clé (`.env`) | `ALEX_PAYMENT_TEST_SECRET_KEY=rk_test_…` | `ALEX_PAYMENT_SECRET_KEY=rk_live_…` |
| Webhook | `https://api.alex-app.fr/payments/webhook/stripe-test` | `https://api.alex-app.fr/payments/webhook/stripe` |
| Secret du webhook | `ALEX_PAYMENT_TEST_WEBHOOK_SECRET` | `ALEX_PAYMENT_WEBHOOK_SECRET` |
| Portail client | `ALEX_STRIPE_TEST_PORTAL_CONFIGURATION` | `ALEX_STRIPE_PORTAL_CONFIGURATION` |
| Factures | `TEST-F2027-000001`, filigrane, jamais transmises | `F2027-000001`, série légale |

Communs aux deux comptes : version d'API `2026-12-16.endive` (`StripeProvider.API_VERSION`, imposée aux deux
webhooks) ; moyens de paiement `ALEX_STRIPE_PAYMENT_METHODS=card,sepa_debit` ; `ALEX_STRIPE_TERMS_CONSENT=true`
une fois l'URL des CGUV renseignée dans le compte.

Serveur : `poney.pianoml.org`, pile `/opt/alex/alex_app`, secrets dans `/opt/alex/alex_app/.env` (chmod 600,
jamais commités), puis `docker compose up -d api`.

**Clé restreinte** (test comme live) : Développeurs → Clés API → Créer une clé restreinte, avec **écriture** :
Products, Prices, Customers, Checkout Sessions, Subscriptions, Subscription schedules, Refunds, Customer portal ;
**lecture** : Events, Webhook endpoints. Elle va directement dans le `.env`, jamais dans un message.

**Événements des deux webhooks** : `checkout.session.completed`, `checkout.session.expired`,
`checkout.session.async_payment_succeeded`, `checkout.session.async_payment_failed`,
`customer.subscription.created`, `customer.subscription.updated`, `customer.subscription.deleted`, `invoice.paid`,
`invoice.payment_failed`, `invoice.payment_action_required`, `charge.refunded`, `charge.dispute.created`,
`charge.dispute.closed`, `payment_intent.processing`.

## 2. Mise en service sur le compte de test

1. Dans le compte de test : clé restreinte, portail client (carte, résiliation en fin de période, historique
   Stripe masqué), webhook `…/stripe-test`.
2. `.env` : les trois variables `…TEST…` du §1, `ALEX_PAYMENT_PROVIDER=stripe`.
3. Administration : `POST /admin/billing/catalog/reconcile` crée ou retrouve dans Stripe les produits et prix du
   catalogue ; `POST /admin/billing/provider/test` → `ok` pour le mode test.
4. Donner `BILLING_TESTER` aux comptes de l'éditeur.
5. Vérifier avec un testeur et la carte `4242 4242 4242 4242` : bandeau « Paiements de test », page Stripe
   « Environnement de test », offre active, facture `TEST-F…`, e-mail avec le lien des CGUV.

Les autres visiteurs voient toujours « Être prévenu de l'ouverture » (`/billing/status` → `paymentsOpen: false`).

Cartes de test : `4242…` (payé), `4000 0027 6000 3184` (3-D Secure), `4000 0000 0000 0341` (refusée après
enregistrement) ; IBAN SEPA de test : `FR1420041010050500013M02606`.

## 3. Ouverture live

1. **Compte live activé** : identité de l'EI, SIREN, IBAN de versement, vérification terminée.
2. **Informations publiques** : nom « ALEX-APP.FR », libellé bancaire `ALEX-APP.FR`, `support@alex-app.fr`,
   téléphone du cabinet, conditions `https://www.alex-app.fr/conditions-generales`, confidentialité
   `https://www.alex-app.fr/confidentialite`.
3. **Réglages** : carte et prélèvement SEPA activés ; e-mails clients de Stripe désactivés (reçus, factures) ;
   relances Smart Retries dans le délai de grâce de 14 jours, puis annulation de l'abonnement ; e-mails 3-D Secure
   de Stripe désactivés ; version d'API par défaut `2026-12-16.endive`.
4. Clé restreinte live, portail client live, webhook live `…/stripe` (§1).
5. `.env` : les trois variables live du §1, `ALEX_STRIPE_TERMS_CONSENT=true`.
6. Administration : `catalog/reconcile` (crée les produits et prix live), `provider/test` → `ok` pour les deux
   modes.
7. **Premier paiement réel** : une recharge de crédits (60 €) par un compte de l'éditeur **sans** le rôle
   testeur ; vérifier commande, facture `F2027-000001`, e-mail ; la rembourser
   (`POST /admin/billing/orders/{id}/refund`) et vérifier l'avoir.

## 4. Modifier un prix

Un prix n'est jamais modifié : il est remplacé, dans la base comme chez Stripe.

1. Administration : `POST /admin/billing/products/{productId}/prices` avec le nouveau montant HT, inactif. L'API
   crée les prix Stripe correspondants (TTC, TVA incluse) dans les deux comptes.
2. Le tester en production avec un compte testeur.
3. `PATCH /admin/billing/prices/{ancien}` `{"active": false}` puis `PATCH …/{nouveau}` `{"active": true}` : les
   nouveaux acheteurs paient le nouveau prix ; l'ancien prix Stripe est archivé quand plus aucun abonnement ne
   l'utilise.
4. Abonnés en cours : `POST /admin/billing/products/{productId}/migrate-subscribers`
   `{"toPriceId": "<nouveau>", "effective": "NEXT_PERIOD"}` (e-mail « Nouveau tarif »). Une hausse se lance au
   moins **30 jours** avant l'échéance visée (CGUV art. 5.5) ; une baisse peut s'appliquer sans délai.
5. Textes : `CATALOG_SNAPSHOT` (`frontend/src/app/content/offres.ts`, prix affichés avant le chargement du
   catalogue) ; CGUV art. 3.2 (`frontend/src/content/conditions-generales.md`) : nouvelle version datée, avec
   `version:`, `BillingTerms.VERSION` et `TERMS_VERSION` identiques (vérifié par les tests), notifiée 30 jours
   avant (art. 14) ; FAQ de `/offres` et ressources qui citent un prix.

## 5. Développement à réaliser

| Lot | Contenu |
| --- | --- |
| Cohabitation — base | `livemode` sur `billing_order`, `billing_subscription`, `invoice`, `payment_event`, `payment_customer`, `trial_usage`, `llm_credit_lot`, `entitlement` ; séries `TF` / `TAV` ; immuabilité limitée au live ; rôle géré `BILLING_TESTER` |
| Cohabitation — prestataire | deux instances Stripe (test, live), choix selon le rôle du compte, webhook `stripe-test`, `provider/test` sur les deux |
| Cohabitation — facturation | numérotation par mode, filigrane PDF, aucune transmission ni export des factures de test, e-mails « [TEST] » |
| Cohabitation — site et admin | bandeau « Paiements de test », filtre live / test des tableaux de bord, suppression des données de test à la demande |
| Alignement du catalogue | références Stripe par mode sur chaque prix ; création des produits (identifiant = code) et prix (TTC, `inclusive`, `lookup_key`, métadonnées HT et TVA) par l'API ; archivage ; `catalog/reconcile` ; idempotence par `lookup_key` |
| Vérification | `BillingFlowTests` et `StripeFlowTests` dans les deux modes ; parcours de bout en bout en production par un testeur |

Les trois prix déjà créés à la main dans le compte de test (`price_1UrlYPC1jy6aMT24XcItFjwJ`,
`price_1UrlYPC1jy6aMT24JsngQSPU`, `price_1UrlYQC1jy6aMT24YNpThY5f`), le portail `bpc_1UrljfC1jy6aMT24r1I87az1` et
le webhook `we_1Urm7cC1jy6aMT24CcH03JTM` (à repointer vers `…/stripe-test`) seront repris par `reconcile`.
