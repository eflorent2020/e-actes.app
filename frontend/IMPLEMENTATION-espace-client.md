# IMPLÉMENTATION — Espace client (lots F2 et F3)

Prompt à donner à un agent de code (Claude Code ou autre), **une phase par session**. Il découpe
[`SPEC-10-espace-client.md`](SPEC-10-espace-client.md) en phases livrables, chacune une PR vers `develop`, testée et
autonome. Prérequis : le socle (lot F1, [`IMPLEMENTATION-socle.md`](IMPLEMENTATION-socle.md)), livré en 1.12.0.

Références (elles font foi en cas de doute, dans cet ordre) :

- `backend/src/main/resources/static/openapi.yaml` — le contrat de l'API ;
- [`SPEC-10-espace-client.md`](SPEC-10-espace-client.md) — les écrans (« §1 » à « §11 » ci-dessous) ;
- [`SPEC-00-socle.md`](SPEC-00-socle.md) — le socle (« §S3 », « §S5 »… pour le distinguer) ;
- `backend/CONCEPTION-facturation.md` (« §F… »), `backend/CONCEPTION-model-router.md` (« §… » du routeur) — les
  règles métier que l'interface affiche (essai, prorata, grâce, crédits, clés).

**Utilisation** : ouvrir une session dans `e-actes.app`, coller la section « Règles communes » puis la section de
la phase, par exemple : « Exécute la phase 3 de `frontend/IMPLEMENTATION-espace-client.md` ». Ne jamais enchaîner
deux phases dans la même PR (sauf instruction contraire de l'utilisateur, notée dans « Suivi »).

**Ordre** : 0 → 1 (backend) → 2 (socle client) → 3 à 7 (lot F2 : compte, facturation, vente) → 8 et 9 (lot F3 :
assistant IA, dépend de la phase 1 pour B9) → 10 (e2e). Les phases 3 à 7 sont indépendantes entre elles une fois la
phase 2 livrée ; 8 et 9 aussi.

---

## Règles communes (à respecter dans chaque phase)

**Avant d'écrire du code**

1. Lire `AGENT.md`, `CONTRIBUTING.md`, `frontend/README.md`, `SPEC-10-espace-client.md` en entier, la partie de
   `SPEC-00-socle.md` citée par la phase, puis le code voisin : `src/app/api/` (`http.ts`, `api-error.ts`, services
   par domaine, `types/index.ts`), `src/app/state/`, `src/app/ui/` (`app-shell`, `route-tabs`, `states`,
   `confirm-dialog`, `secret-once`, `data/*`, `charts/*`), `src/app/pages/compte/(espace)/`, `src/app/routes.ts`.
   Le banc d'essai `/admin/composants` montre chaque composant en situation.
2. Partir de `develop` à jour : `git switch develop && git pull && git switch -c feat/front-client-<n>-<sujet>`.
3. Dans `frontend/` : `npm ci && npx vitest run && npm run build && npm run budget` — l'état de départ doit être
   vert (lire la sortie de Vitest en entier : une « Unhandled error » fait échouer la CI même si le résumé dit
   « passed »). Sinon, s'arrêter et le signaler.

**Conventions du dépôt** (en place depuis le socle, à suivre)

- Tout appel passe par un service de `src/app/api/` (jamais `HttpClient` ailleurs) ; types nommés tirés de
  `api/types/index.ts`, régénérés par `npm run api:types` quand le YAML change (contrôlé en CI).
- Erreurs : `ApiError` (`code`, `status`, `retryAfter`) ; messages par `authErrorMessage` (table §S3.4, à compléter
  pour chaque nouveau code rencontré) ; erreurs de champ par `applyServerErrors`.
- Écrans : composants autonomes, `OnPush`, signaux ; chaque écran gère les états du §S6 (`ea-skeleton`,
  `ea-empty`, `ea-error` avec « Réessayer », `ea-notice` pour un service désactivé) ; **une tuile ou un bloc en
  erreur n'empêche pas les autres** (chargements indépendants, en parallèle).
- Composants : réutiliser ceux du socle (`ea-money`, `ea-date`, `ea-status-badge`, `ea-stat`, `ea-gauge`,
  `ea-data-table`, `ea-filter-bar`, `ea-copy-field`, `ea-secret-once`, `ea-confirm-dialog`, `ea-timeline`,
  `ea-chart-bar`, `ea-sparkline`) ; en créer un nouveau seulement s'il manque, dans `src/app/ui/`, préfixe `ea-`.
  **Classes CSS** : vérifier qu'un nom n'existe pas déjà dans `src/styles/*.css` (collision `.dialog` vécue en F1).
- Formats : `ui/data/format.ts` uniquement (Europe/Paris, `fr-FR`, HT/TTC explicites, micro-euros jamais bruts).
- Routes : chaque nouvelle route dans `src/app/routes.ts` ; tout `/compte/*` est `noindex` automatiquement
  (`seo.ts`). **Projection de contenu** : un élément projeté dans un emplacement nommé (`[meta]`, `heading`…) doit
  être à la racine du contenu, jamais dans un `@if` (sinon il tombe dans l'emplacement par défaut) — mettre le
  `@if` à l'intérieur.
- Formulaires : `ea-field` (libellé associé) ; un `<select>` piloté par l'état utilise `[selected]` sur les
  options, pas `[value]` sur le select.
- **Tests** : règle d'`AGENT.md` — toute fonction de complexité cognitive > 5 (`./bin/cccc frontend/src --format
table`) ou contenant une expression régulière ; logique d'écran extraite en fonctions pures dans un fichier
  voisin (`*.ts` + `*.spec.ts`) plutôt que testée à travers le composant. Tout `subscribe` d'un test qui peut
  échouer a son gestionnaire d'erreur.

**Invariants à ne jamais casser**

- **Aucune activation sur la foi du retour navigateur** (§3.4) : après un paiement, l'interface attend l'état du
  serveur (polling borné, §S3.3) et le dit ; elle n'affiche jamais « actif » avant lui.
- **Clé `alx_…`** : affichée une seule fois (`ea-secret-once`), jamais dans l'URL, le stockage local, un journal ou
  un message d'erreur, oubliée à la fermeture ; la clé collée dans « Tester ma configuration » n'est ni stockée ni
  envoyée ailleurs qu'à `/api/llm/v1/*`.
- Jamais affiché au client : prix d'achat, marge, taux de change, identifiant de fournisseur ou du prestataire de
  paiement (§S7) — seulement ce que l'API client renvoie.
- Montants : toujours HT **et** TTC quand on parle d'un prix ; l'estimation d'un prorata est dite « indicative ».
- Le site public n'embarque rien de l'espace client hors de `/offres` ; budget JS initial ≤ 150 ko
  (`npm run budget`) ; uPlot reste réservé à `/admin` (les graphiques client sont les SVG maison).
- `503 BILLING_DISABLED` / `BILLING_NOT_CONFIGURED` (paiements fermés en production tant que le mode test Stripe
  n'est pas validé) : jamais d'erreur technique — bandeau « Les souscriptions ouvrent bientôt », actions
  désactivées avec la raison.

**Fin de phase**

1. `npx vitest run` (sortie lue en entier), `npm run build`, `npm run budget` verts ; `./bin/cccc` relu ; `npm run
format` limité aux fichiers touchés (ne pas reformater le reste du dépôt).
2. Vérification manuelle contre la pile locale (`docker compose --profile localdb up -d`, Garage initialisé — voir
   `README.md` —, paiements `fake`, `npm start`) des parcours de la phase, clair et 375 px / 1280 px, captures dans
   la PR. Comptes de test : inscription par l'API, lien de confirmation lu dans `docker logs alex-api-1` ; l'API
   limite les emails à 10 par heure et par IP (redémarrer `api` au besoin).
3. `routes.ts`, `frontend/README.md` et ce fichier (« Suivi ») à jour.
4. Commit(s) clairs, push, `gh pr create --base develop` : résumé, sections de la spec couvertes, écarts et
   pourquoi, comment tester.
5. **Écart de spécification** : ne pas improviser en silence — l'écrire dans la PR et proposer la modification de
   `SPEC-10-espace-client.md` dans la même PR.

**S'arrêter et demander** si : la base de départ est rouge ; le contrat contredit la spec (champ absent, réponse non
typée qu'il faudrait deviner) ; un besoin backend non listé en phase 1 apparaît ; une dépendance nouvelle paraît
nécessaire ; une règle métier (prix, prorata, crédits) n'est pas écrite dans les conceptions.

---

## Phase 0 — Lecture et vérifications (sans PR)

But : lever les inconnues du contrat avant d'écrire des écrans. Rapport dans la conversation.

- **Réponses non typées** dans `openapi.yaml` (`type: object, additionalProperties: true`) : au moins
  `GET /account/llm/usage` ; vérifier aussi `/account/llm/requests`, `/account/llm/wallet` (`lots`, `movements`),
  `/account/llm/alerts`, `/account/billing/entitlements`. Lire les contrôleurs Java correspondants et noter la
  forme réelle (champs, unités : micro-euros ou centimes, période, curseur) — c'est l'entrée de la phase 1.
- **Factures** : le schéma `BillingInvoice` n'a ni « objet » (lignes) ni lien avoir → facture corrigée (§5.1) ;
  vérifier ce que renvoie le contrôleur et ce qu'il faudrait ajouter.
- **Sauvegardes** : la date d'effacement prévue après résiliation (`backup_retention`, §7) est-elle exposée par
  `GET /account/backup` ?
- **Abonnement** : champs utiles présents (`graceUntil`, `pendingChangeAt`, `paymentProcessing`, `trialEnd`,
  `cancelAtPeriodEnd`) ; d'où vient le lien « Valider le paiement » (3-D Secure, `BILLING_PAYMENT_ACTION_REQUIRED`) ;
  comment l'estimation du prorata peut être calculée côté interface (§3.3) ou s'il faut un aperçu serveur.
- **Parcours de paiement en local** : `POST /account/billing/checkout` avec le prestataire `fake` → quelle page,
  quels retours (`?abonnement=`, `?commande=`, `annule=1`), comment simuler succès, échec, SEPA (tag « Payments
  (test provider) »).
- **Catalogue public** : `GET /billing/catalog` pendant le build (pré-rendu de `/offres`) n'est pas joignable en CI
  → proposer : copie statique versionnée (`src/app/content/offres.ts`), rafraîchie au chargement.
- **Clés et Copilot** : `PATCH /account/llm/keys/{id}` (champs modifiables), `expiresInDays` accepté, limite de 10 ;
  `GET /llm/v1/models` et `/llm/v1/usage` appelés depuis le navigateur avec une clé `alx_` (same-origin via
  `/api/llm/v1`, en-têtes acceptés, format d'erreur OpenAI et non RFC 9457 → message à prévoir).
- **Captures de Copilot** (§4.5) : en existe-t-il dans le dépôt ou le plugin ? Sinon, prévoir un pas-à-pas texte et
  les demander à l'utilisateur.
- Mesurer le bundle de `/compte` et de `/offres` (référence pour le budget).

Livrable : un rapport court (formes réelles des réponses, champs manquants, décisions proposées), et la liste
définitive des travaux backend de la phase 1.

## Phase 1 — Compléments backend : B8, B9 et typage du contrat (PR backend)

But : que chaque écran F2 / F3 ait une API typée. Suit les règles de `backend/` (`./mvnw verify`, Testcontainers,
`SpecContractTests`, aucune donnée interne exposée au client, Javadoc en anglais).

À faire

- **B8 — Sessions du compte** (§9) : `GET /account/sessions` (id, appareil / navigateur lisible, créée le, dernière
  activité, « cette session »), `DELETE /account/sessions/{id}`, `DELETE /account/sessions` (« se déconnecter
  partout » sauf la session courante). Jamais l'empreinte du cookie ni l'adresse IP complète.
- **B9 — Configuration Copilot** (§4.5) : `GET /account/llm/config` → URL de base, modèle conseillé (route par
  défaut du compte), routes visibles (nom affiché, prestataire, zone, prix client par million de tokens), même
  contenu que `/desktop/llm/v1/config` mais pour la session du site.
- **Typage** : remplacer les `additionalProperties: true` relevés en phase 0 par des schémas nommés (sans changer
  les réponses, ou en le disant) ; ajouter à `BillingInvoice` ce qui manque pour §5.1 si la phase 0 l'a validé
  (objet / lignes, facture corrigée d'un avoir) ; exposer la date d'effacement des sauvegardes si absente.
- Corriger au passage les écarts du contrat relevés en F1 : énumération `Problem.code` complète, `Resource`
  incluant `https://api.alex-app.fr/backup`, durée du lien de suppression (30 min dans le code).
- `cd frontend && npm run api:types` et committer `src/app/api/types/openapi.d.ts` dans la même PR.

Critères d'acceptation

- `./mvnw verify` vert ; chaque nouvelle route dans `openapi.yaml` et couverte par un test d'intégration.
- « Se déconnecter partout » ferme les autres sessions, pas la courante.
- `GET /account/llm/config` ne contient ni prix d'achat, ni marge, ni identifiant de fournisseur.

## Phase 2 — Socle de l'espace client (§1, §S3.3)

But : services, état partagé et navigation dont toutes les phases suivantes dépendent.

À faire

- Services : `api/billing.api.ts` (produits, catalogue, checkout, commandes, abonnements, changement, changement
  prévu, portail, factures, droits) et `api/llm.api.ts` (consommation, journal, CSV, portefeuille, clés, alertes,
  config) ; `api/llm-key.api.ts` à part pour `GET /llm/v1/models` et `/llm/v1/usage` **avec la clé collée** (en-tête
  `Authorization: Bearer`, sans cookie de session, erreurs au format OpenAI converties en message).
- `state/account-summary.ts` (§S3.3) : `GET /account/billing/subscriptions` + `GET /account/billing/entitlements` +
  portefeuille IA, chargés une fois par session, **invalidés après toute action d'abonnement ou d'achat** ; dérivés
  (fonctions pures testées) : offre actuelle et sa puce (« Cabinet — IA Essentiel », « Essai jusqu'au 12/03 »,
  « Sans abonnement »), rôle IA, actions à faire (§2.1, par gravité).
- Onglets dans l'ordre du §1 (Vue d'ensemble, Assistant IA, Abonnement, Factures, Appareils, Sauvegardes, Profil,
  Sécurité) avec **badges** : ⚠ crédits < 10 % ou épuisés, « Essai · J-12 » / « Impayé », nouveaux documents
  depuis la dernière visite (mémoire locale du navigateur, `try/catch`), confirmation de sauvegarde en attente,
  identité de facturation manquante. Badge lisible par les lecteurs d'écran (texte, pas seulement une icône).
- Mobile : onglets défilants, **l'onglet actif centré** au chargement et au changement.
- En-tête du compte : ajouter la puce d'offre.
- Polling générique borné (`state/poll.ts` ou fonction utilitaire) : intervalle, durée max, arrêt au démontage et
  quand l'onglet est masqué ; réutilisé par les phases 5 et 6.

Critères d'acceptation

- Les badges reflètent l'état réel (compte sans abonnement, en essai, impayé, sans profil).
- Une action d'abonnement invalide le résumé : l'en-tête et les badges se mettent à jour sans recharger la page.

Tests : dérivés du résumé (offre, puce, actions par gravité, jours d'essai restants), badge « nouveaux documents »,
polling (fin par succès, par délai, par démontage).

## Phase 3 — Vue d'ensemble (§2)

À faire

- Bandeau d'actions (§2.1) par gravité, chacune avec son lien : paiement à valider, impayé avec « accès maintenu
  jusqu'au {graceUntil} », confirmation de sauvegarde, profil manquant, email non confirmé, crédits épuisés / < 10 %.
- Quatre tuiles `ea-stat` : Offre (statut, échéance ou fin d'essai, montant TTC), Assistant IA (`ea-gauge` inclus +
  crédits achetés, « 12,40 € restants jusqu'au 31/01 »), Sauvegarde (volume / quota, dernière synchronisation),
  Appareils (nombre, dernier utilisé). Chaque tuile charge et échoue seule (§2.2).
- Trois derniers documents (téléchargement direct du PDF) ; raccourcis « Configurer l'assistant dans Obsidian »
  (`/compte/assistant-ia#copilot`), « Télécharger mes factures de l'année ».
- Remplace la vue d'ensemble minimale du socle.

Critères d'acceptation : une API en erreur (simulée) laisse les trois autres tuiles intactes, avec « Réessayer » sur
la sienne ; aucun bandeau quand tout va bien.

## Phase 4 — Profil, Sécurité, Appareils, Sauvegardes (§6 à §9)

À faire

- **Profil** : textes du §8 (exigé avant tout achat, un essai par SIREN, s'applique aux prochaines factures) ;
  composant du formulaire extrait (`ui/billing-profile-form.ts`) pour être réutilisé **dans le flux d'achat**
  (phase 6) ; `?retour=` conservé.
- **Sécurité** : bloc **Sessions** (B8) — liste, « Se déconnecter » par session, « Se déconnecter partout »
  (confirmation) ; conséquences de la suppression complétées (§9 : abonnements résiliés, sauvegardes effacées,
  factures conservées 10 ans, crédits perdus).
- **Appareils** : services autorisés par appareil (OCR, MCP, sauvegarde, IA), dernière utilisation, expiration de
  l'autorisation, clé IA d'appareil liée ; texte « Un appareil perdu ou volé ? Retirez-le… ».
- **Sauvegardes** : quota de l'offre et devenir à la fin de l'abonnement (« conservées 30 jours, puis effacées »,
  date prévue si exposée, lien « Me réabonner »).

Critères d'acceptation : « Se déconnecter partout » ferme une seconde session ouverte dans un autre navigateur, pas
la courante.

## Phase 5 — Factures et achats (§5)

À faire

- `/compte/factures` : `ea-data-table` (numéro, date, objet, période, HT · TVA · TTC, statut « Payée le … »,
  « Télécharger le PDF ») ; avoir avec badge et lien vers la facture corrigée ; filtres année, type, recherche par
  numéro (`ea-filter-bar`, état dans l'URL) ; **totaux de l'année** (HT, TVA, TTC) ; « Télécharger tout » (PDF de
  l'année filtrée, l'un après l'autre) ; mentions Factur-X et lien vers le profil ; état vide du §5.1.
- Téléchargement : lien direct vers `/api/account/billing/invoices/{id}.pdf` (cookie de session, nom de fichier
  par `Content-Disposition`), pas de lecture du PDF en JavaScript.
- `/compte/achats` : liste des commandes (produit, date, montant, statut, facture liée) ; **retour de paiement**
  `?commande={id}` : polling de `GET /account/billing/orders/{id}` (2 s, 60 s max) puis « paiement en cours de
  confirmation, nous vous écrivons » ; cas SEPA ; échec ; remplace l'écran d'attente du socle.

Critères d'acceptation (pile locale, prestataire `fake`) : une recharge payée apparaît en « Payée » avec sa facture
téléchargeable ; une commande laissée en attente affiche le message de délai, sans jamais « payée ».

Tests : totaux de l'année (avoirs déduits), regroupement par année, libellé de statut de commande, fin du polling.

## Phase 6 — Abonnement et parcours de souscription (§3)

À faire

- **Sans abonnement** (§3.1) : les deux offres BASE (`GET /account/billing/products`, `eligible` et sa raison
  traduite), « Essayer 90 jours » / « Souscrire », lien vers `/offres`.
- **Avec abonnement** (§3.2) : offre et contenu, statut, période / essai avec compte à rebours, changement prévu +
  « Annuler ce changement », droits (origine, échéance), historique (`ea-timeline`), « Gérer ma carte et ma
  résiliation » (portail, nouvel onglet).
- **Changer de niveau** (§3.3) : comparaison côte à côte, **effet dit avant confirmation** (montée immédiate avec
  prorata indicatif, descente à la fin de la période avec le sort des crédits, pendant l'essai sans frais), bouton
  libellé par l'effet ; après une montée : polling de l'abonnement (30 s) puis « Paiement en cours de
  confirmation ».
- **Souscrire** (§3.4) : profil manquant → formulaire dans le flux (composant de la phase 4) puis retour au choix ;
  récapitulatif (HT/TTC, essai, « aucun prélèvement avant le … », CGV à cocher, « un essai par cabinet ») ;
  checkout → page du prestataire ; retour `?abonnement=` : polling jusqu'à `TRIALING`/`ACTIVE` (60 s) puis écran de
  bienvenue (relier Obsidian, configurer l'assistant) ; `annule=1` : « Paiement interrompu, rien n'a été
  prélevé » + « Reprendre ».
- Codes d'erreur traduits (§S3.4) : `BILLING_PROFILE_REQUIRED` (avec lien `?retour=`), `ALREADY_SUBSCRIBED`,
  `TRIAL_ALREADY_USED`, `TOO_MANY_PENDING`, `BILLING_DISABLED`.

Critères d'acceptation (prestataire `fake`) : essai souscrit de bout en bout, montée puis descente programmée puis
annulée ; aucun écran ne montre l'offre active avant l'état serveur.

Tests : texte d'effet d'un changement (montée, descente, essai), estimation du prorata, compte à rebours d'essai,
éligibilité et raison.

## Phase 7 — Page de vente `/offres` (§10)

À faire

- Données : copie statique versionnée du catalogue (décision de la phase 0) pour le pré-rendu, **rafraîchie au
  chargement** par `GET /billing/catalog` ; page indexée (retirer le `noindex` et l'entrée de `NOINDEX_ROUTES`
  posés par le socle), métadonnées et données structurées comme les autres pages publiques.
- Deux cartes BASE, offre IA mise en avant ; bascule « Essai gratuit de 90 jours » ; prix HT en grand, TTC dessous ;
  contenu de chaque offre ; recharge de crédits en dessous (réservée à l'offre IA) ; FAQ du §10.
- Boutons : non connecté → inscription puis retour au choix ; connecté → parcours de la phase 6 ;
  `BILLING_DISABLED` → « Être prévenu de l'ouverture ».
- Budget : `/offres` n'embarque pas l'espace client ; mesure dans la PR.

Critères d'acceptation : la page pré-rendue affiche des prix sans JavaScript ; un prix modifié côté API apparaît au
chargement ; paiements fermés → aucun bouton « Souscrire » actif.

## Phase 8 — Assistant IA : offre, consommation, alertes (§4.1, §4.2, §4.6)

À faire

- Sous-sections à ancres (`#consommation`, `#credits`, `#cles`, `#copilot`, `#alertes`), navigation interne.
- **Sans offre IA** (§4.1) : mode « votre propre clé », lien `/ressources/apportez-votre-ia`, encadré de l'offre IA
  → changement de niveau ; cas `LLM_ACCESS_ENDED`.
- **Consommation** (§4.2) : `ea-gauge` (inclus, réservé, portefeuille) et phrase de synthèse ; période et seuils ;
  dépense par jour (`ea-chart-bar`) et par modèle (barres empilées : étendre `ea-chart-bar` ou un nouveau composant
  SVG, **pas uPlot**) ; tableaux par clé et par modèle (zone affichée) ; historique des 12 périodes ; export CSV
  (lien direct) ; **journal des requêtes** paginé par curseur (« Charger plus »), avec la mention fixe sur la
  conservation des métadonnées.
- **Alertes** (§4.6) : seuils de l'offre, interrupteur « Ne pas m'alerter avant 100 % », rappel des alertes toujours
  envoyées.

Critères d'acceptation : compte sans `LLM_ROUTER` → jamais d'écran vide ; journal : « Charger plus » ajoute la page
suivante sans doublon ; tokens et montants aux formats du socle.

Tests : phrase de synthèse de la jauge (inclus puis crédits achetés), agrégation par jour / modèle, curseur.

## Phase 9 — Assistant IA : crédits, clés, Copilot (§4.3 à §4.5)

À faire

- **Crédits** (§4.3) : solde, réservé, prochaine expiration ; lots (origine, restant, expiration, gelé et pourquoi) ;
  mouvements paginés par curseur (montant signé) ; règle de consommation affichée ; **acheter des crédits** (famille
  `LLM_CREDITS`, parcours commande de la phase 5) ; bandeau de solde négatif.
- **Clés** (§4.4) : liste (personnelle / appareil, préfixe, dates, budget, modèles, statut) ; **créer**
  (`expiresInDays` 30/90/365, budget mensuel, modèles autorisés) → `ea-secret-once` : « J'ai copié la clé » actif
  après copie ou après « Je l'ai notée autrement », fermeture sans copie confirmée ; **« Je ne retrouve plus ma
  clé »** = régénérer aux mêmes réglages puis proposer la révocation de l'ancienne (cochée par défaut) ; modifier
  (`PATCH`) ; révoquer avec confirmation ; limite de 10 clés ; rappel de l'email `LLM_KEY_CREATED` ; clés d'appareil :
  révocation seule. Étendre `ea-secret-once` (copie de la configuration, « notée autrement ») plutôt que le dupliquer.
- **Copilot** (§4.5) : pas-à-pas (captures si fournies), URL de base et modèle conseillé en `ea-copy-field` (B9),
  autres modèles (nom, prestataire, zone, prix par million de tokens), « Créer une clé pour Copilot » ou
  « Régénérer », **« Copier la configuration »** (avec la clé seulement si elle vient d'être créée), conseil du
  streaming ; **« Tester ma configuration »** : clé collée → `GET /llm/v1/models` + `/llm/v1/usage` (service de la
  phase 2), résultat « Clé valide · N modèles · 12,40 € restants », clé oubliée aussitôt.

Critères d'acceptation : une clé créée n'est plus visible nulle part après fermeture (ni DOM, ni stockage, ni
URL) ; régénération : la nouvelle clé fonctionne au test, l'ancienne est refusée une fois révoquée ; 11ᵉ clé →
message et invitation à révoquer.

Tests : réglages repris à la régénération, texte de configuration copiée, interprétation de la réponse du test (clé
valide, invalide, sans crédit), règle de consommation des lots.

## Phase 10 — Parcours e2e et accessibilité (§S8)

À faire (Playwright existant, `e2e/`, contre la pile locale, prestataire `fake`)

- Parcours : souscription avec essai (profil dans le flux, retour, bienvenue) ; changement de niveau ; achat d'une
  recharge et facture téléchargée ; création, copie et test d'une clé, puis régénération et révocation ; « se
  déconnecter partout ».
- `expectAccessible` (axe, `main`) sur chaque écran de l'espace client et sur `/offres`.
- Budget et mesure de `/offres` dans la PR.
- **Pas d'e2e en CI pour l'instant** (décision de l'utilisateur, déc. 2026) : `npm run e2e` reste local ; le README
  dit comment le lancer. Les comptes de test respectent la limite d'emails (réutiliser un compte par parcours).

Critères d'acceptation : `npm run e2e` vert depuis une pile neuve ; aucune violation grave ou critique.

---

## Suivi

Exécuté en une seule branche, `feat/front-espace-client`, un commit par phase (PR #139), à la demande.

| Phase                                           | État                       | Écarts                                                                                                      |
| ----------------------------------------------- | -------------------------- | ----------------------------------------------------------------------------------------------------------- |
| 0 — Lecture et vérifications                    | fait (constats dans la PR) | —                                                                                                           |
| 1 — Backend : B8, B9, typage du contrat         | fait                       | + `by_day`, état des alertes, objet des factures, avoir → facture corrigée, `purgeAfter` des sauvegardes    |
| 2 — Socle de l'espace client                    | fait                       | —                                                                                                           |
| 3 — Vue d'ensemble                              | fait                       | —                                                                                                           |
| 4 — Profil, Sécurité, Appareils, Sauvegardes    | fait                       | —                                                                                                           |
| 5 — Factures et achats                          | fait                       | + `scripts/dev-seed-catalog.sql` (catalogue, plan d'essai, vendeur fictif) pour la pile locale              |
| 6 — Abonnement et souscription                  | fait                       | estimation du prorata côté interface (indicative) ; historique dérivé des dates de l'abonnement             |
| 7 — Page de vente `/offres`                     | fait                       | + `GET /billing/status` (public) : aucun autre moyen de savoir, sans session, que les paiements sont fermés |
| 8 — Assistant IA : offre, consommation, alertes | fait                       | barres empilées en SVG (couleur + légende + tableau ; pas encore de motifs par série)                       |
| 9 — Assistant IA : crédits, clés, Copilot       | fait                       | pas de captures de Copilot (à fournir) : pas-à-pas textuel                                                  |
| 10 — e2e et accessibilité                       | fait                       | e2e locaux seulement (pas en CI, décision de déc. 2026)                                                     |
