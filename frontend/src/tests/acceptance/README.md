# Tests d'acceptance — production

Des parcours complets joués **contre www.alex-app.fr**, après chaque release (workflow `Acceptance`,
`.github/workflows/acceptance.yaml`), jamais sur une branche. CodeceptJS (helper Playwright) pour le site, HTTP
« comme curl » pour le plugin Obsidian (`support/plugin.js`), accès direct à la base pour préparer et nettoyer.

## Parcours

- `tests/subscribe_test.js` : un cabinet crée son compte sur le site, confirme son adresse (lien tiré en base,
  comme le serveur l'enverrait), devient testeur de la facturation, souscrit l'offre IA sans essai et paie sur la
  page Stripe **de test** (carte `4242…`) ; l'abonnement est actif, les droits ouverts, la facture `TEST-F…` émise ;
  puis le plugin interroge l'assistant IA avec une clé du compte.
- `tests/lifecycle_test.js` : la vie d'un abonnement sur une **horloge de test Stripe** (les mois passent en
  minutes, Stripe envoie ses vrais webhooks) :
  - renouvellement mensuel facturé, puis carte refusée (`pm_card_chargeCustomerFail`) à l'échéance suivante :
    abonnement impayé avec délai de grâce, e-mail au client, aucune facture pour la période impayée ;
  - essai de 30 jours : rien de facturé pendant l'essai, puis premier prélèvement, abonnement actif, facture et
    e-mail de conversion.

  Le compte est préparé par l'API du site depuis le navigateur (`support/site.js`) et rattaché à un client Stripe
  vivant sur l'horloge. Supprimer l'horloge (nettoyage) supprime ses clients et abonnements.
- `tests/payments_test.js` : prélèvement SEPA, contestation bancaire ; `tests/admin_refund_test.js` : remboursement
  par un administrateur (second facteur).
- `tests/accessibility_test.js` : ce que déclare `/accessibilite` (WCAG 2.2 AA) : toutes les pages du sitemap et les
  pages d'accès au compte, à 1280 et 390 px, analysées par axe-core ; aucune non-conformité tolérée. Sans compte
  créé (les pages connectées sont vérifiées sur le site construit, avant la release).

## État propre et rejouable

Les comptes créés s'appellent tous `acceptance+…@alex-app.fr` (`ACCEPTANCE_EMAIL_DOMAIN`). `support/accounts.js#cleanup`
supprime tout ce qu'ils ont laissé : leurs clients Stripe de test (ce qui annule leurs abonnements), puis en base,
dans une transaction, factures de test, essais, événements, droits, e-mails, le compte (qui emporte clés, sessions,
crédits) et ses commandes et abonnements, et remet la numérotation de test à zéro s'il ne reste aucune facture de
test. Il tourne avant le run (restes d'un run interrompu), après (`teardown`), et encore dans le workflow
(`if: always()`). Une facture réelle n'étant jamais supprimable, un compte d'acceptance qui aurait payé pour de
vrai arrête le nettoyage au lieu d'être effacé.

## Accès à la base

Par SSH vers une **commande forcée** du serveur, `/usr/local/sbin/alex-acceptance-sql`
(`deploy/acceptance/`) : SQL sur l'entrée standard, exécuté avec le rôle `alex` (son schéma seulement), en une
transaction. La clé SSH du workflow n'ouvre que cette commande (`deploy/acceptance/install.sh <clé publique>`).
`support/db.js` : `exec`, `rows`, `one`, `until` (attendre l'effet d'un webhook), `emailToken` (lien d'e-mail).

## Lancer

```
ACCEPTANCE_DB_SSH=root@poney.pianoml.org \
ACCEPTANCE_STRIPE_TEST_KEY=sk_test_… \
npm run acceptance            # ACCEPTANCE_SHOW=1 pour voir le navigateur
```

| Variable                     | Rôle                                                         |
| ---------------------------- | ------------------------------------------------------------ |
| `ACCEPTANCE_BASE_URL`        | le site (`https://www.alex-app.fr`)                          |
| `ACCEPTANCE_DB_SSH`          | `utilisateur@hôte` de la commande forcée                     |
| `ACCEPTANCE_SSH_KEY_FILE`    | la clé SSH (le workflow l'écrit depuis `ACCEPTANCE_SSH_KEY`) |
| `ACCEPTANCE_STRIPE_TEST_KEY` | clé du compte Stripe **de test** (une clé live est refusée)  |
| `ACCEPTANCE_EMAIL_DOMAIN`    | domaine des adresses de test (`alex-app.fr`)                 |

Limites : l'API accepte 10 e-mails par heure et par adresse IP (trois inscriptions par run) ; l'assistant consomme
quelques jetons réels chez Mistral, imputés aux crédits de test du compte.
