# IMPLÉMENTATION — Socle du frontend connecté (lot F1)

Prompt à donner à un agent de code (Claude Code ou autre), **une phase par session**. Il découpe le lot F1 de
[`SPEC-00-socle.md`](SPEC-00-socle.md) (§10) en phases livrables, chacune une PR vers `develop`, testée et
autonome. Les lots F2 à F7 (écrans de [`SPEC-10-espace-client.md`](SPEC-10-espace-client.md) et
[`SPEC-20-administration.md`](SPEC-20-administration.md)) feront l'objet de leurs propres prompts.

Références (elles font foi en cas de doute, dans cet ordre) :
- `backend/src/main/resources/static/openapi.yaml` — le contrat de l'API (codes d'erreur, schémas, opérations ⚿
  « Sensitive ») ;
- [`SPEC-00-socle.md`](SPEC-00-socle.md) — le socle (« §1 » à « §10 » ci-dessous) ;
- [`../backend/CONCEPTION-admin-otp.md`](../backend/CONCEPTION-admin-otp.md) — le 2ᵉ facteur des admins (« §A1 » à
  « §A10 ») ;
- `DESIGN.md` (flux d'authentification, `/autoriser`), `frontend/README.md`.

**Utilisation** : ouvrir une session dans `e-actes.app`, coller la section « Règles communes » puis la section de
la phase, par exemple : « Exécute la phase 2 de `frontend/IMPLEMENTATION-socle.md` ». Ne jamais enchaîner deux
phases dans la même PR.

**Ordre** : la priorité absolue du lot (§1) est le **2ᵉ facteur admin** (un admin est bloqué sur `/admin/**`
depuis la 1.11.0) et les **liens d'e-mails cassés**. Les phases 1 à 5 y mènent au plus court ; les phases 6 à 8
complètent le socle pour les lots F2 et suivants.

---

## Règles communes (à respecter dans chaque phase)

**Avant d'écrire du code**
1. Lire `AGENT.md`, `CONTRIBUTING.md`, `frontend/README.md`, `SPEC-00-socle.md` en entier, puis les sections citées
   par la phase. Lire le code voisin avant d'en écrire : `src/app/auth/*` (`AuthService`, `auth-errors.ts`,
   `validators.ts`, `api.ts`), `src/app/pages/compte/*` (`tabs.ts`), `src/app/ui/*` (`field.ts`, `alert.ts`,
   `icon.ts`, `account-menu.ts`), `src/styles/*`, `src/app/routes.ts`, `vite.config.ts`, `Caddyfile`.
2. Partir de `develop` à jour : `git switch develop && git pull && git switch -c feat/front-socle-<n>-<sujet>`.
3. Dans `frontend/` : `npm ci && npx vitest run && npm run build` — l'état de départ doit être vert. Sinon,
   s'arrêter et le signaler.

**Conventions du dépôt** (déjà en place, à suivre)
- Angular 22 + AnalogJS 3, composants autonomes, **signaux** (`signal`, `computed`, `resource()` /
  `httpResource()`), pas de store global, pas de NgModule. TypeScript strict.
- Routes de fichiers dans `src/app/pages/` ; **chaque nouvelle route dans `src/app/routes.ts`** (pré-rendu et
  sitemap), sinon 404 en production. Les pages connectées sont pré-rendues en coquille (état « vérification de
  session »), **sans aucune donnée personnelle dans le HTML**, et exclues du sitemap (`noindex`).
- Composants préfixés `ea-`, dans `src/app/ui/` ; styles à partir des jetons existants (`--brand-*`, `--ink-*`,
  `--line`, `--danger`, `--fs-*`) — pas de nouvelle couleur en dur, mode sombre compris.
- Interface en **français** (vouvoiement, §7) ; commentaires et noms de code en anglais, comme l'existant.
- API same-origin `/api/...`, cookie de session `HttpOnly` ; CSRF par `X-XSRF-TOKEN` (§3.1).
- **Tests** : règle d'`AGENT.md` — tester toute fonction de complexité cognitive > 5 (mesurée avec
  `./bin/cccc frontend/src --format table`) ou contenant une expression régulière ; plus les tests de composants
  imposés par §8 (`ea-secret-once`, `ea-stepup-dialog`, intercepteur de re-vérification). Vitest (`*.spec.ts`).
- Dépendances : versions **épinglées** (sans `^`), licence compatible AGPLv3 vérifiée en phase 0. Toute dépendance
  absente de la liste de la phase 0 : s'arrêter et demander.

**Invariants à ne jamais casser**
- Aucun jeton, secret ou code TOTP en `localStorage`, `sessionStorage`, dans une URL ou dans un journal (`console`
  compris). Une clé ou un secret affiché une fois disparaît de la mémoire à la fermeture de l'écran.
- Aucune donnée personnelle dans les URL (pas d'e-mail en paramètre ; les UUID sont admis) ni dans le HTML
  pré-rendu.
- Les gardes de route ne sont **pas** une sécurité (§4.1) : ne jamais masquer côté client une vérification que le
  serveur ne ferait pas ; aucun écran ne suppose un droit sans l'avoir lu de l'API.
- Jamais afficher au client : prix d'achat, marge, taux de change, identifiant de fournisseur ou du prestataire de
  paiement (§7).
- Le site public ne charge **rien** de l'administration (routes paresseuses) ; Simple Analytics jamais sur
  `/compte/*` ni `/admin/*` (§4.4).
- Les pages publiques existantes (`/`, `/securite`, `/ressources/…`, etc.) et le parcours `/autoriser` de l'app de
  bureau ne changent pas de comportement (non-régression vérifiée à la main à chaque phase).
- Une requête d'écriture n'est **jamais** rejouée automatiquement, sauf après une re-vérification ⚿ réussie (§4.3).

**Fin de phase**
1. `npx vitest run` et `npm run build` verts ; `./bin/cccc frontend/src --format table` relu pour les nouvelles
   fonctions ; `npm run format` passé sur les fichiers touchés.
2. Vérification manuelle contre la pile locale (`docker compose up` à la racine, ou `npm start` avec l'API
   locale) des parcours de la phase, avec captures d'écran (clair et sombre, 375 px et 1280 px) dans la PR.
3. `routes.ts` (commentaire d'en-tête et `ROUTES`), `frontend/README.md` (section *Layout*) et `Caddyfile` à jour
   si la phase les touche.
4. Mettre à jour la ligne de la phase dans « Suivi » en bas de ce fichier.
5. Commit(s) clairs, push, `gh pr create --base develop` avec : résumé, sections de la spec couvertes, écarts
   éventuels par rapport à la spec (et pourquoi), comment tester.
6. **Écart de spécification** : si une règle de la spec est impossible ou nettement améliorable, ne pas
   improviser en silence — l'écrire dans la PR et proposer la modification de `SPEC-00-socle.md` dans la même PR.

**S'arrêter et demander** si : la base de départ est rouge ; le contrat OpenAPI contredit la spec (code d'erreur,
champ, route absente) ; un besoin backend non listé au §9 apparaît ; une dépendance nouvelle non validée en
phase 0 paraît nécessaire ; une modification touche du code hors du périmètre de la phase.

---

## Phase 0 — Lecture et vérifications (sans PR)

But : réduire les surprises avant la phase 1. Rapport dans la conversation.

- Lire `SPEC-00-socle.md`, `CONCEPTION-admin-otp.md` et survoler SPEC-10 / SPEC-20 (pour ne pas fermer de portes).
- Confronter la spec à `openapi.yaml` et noter tout écart :
  - réponse de `POST /auth/login` (`mfaRequired`), `/auth/otp/status|verify|step-up|enroll|enroll/confirm`,
    codes de secours, schémas `OtpStatus`, `OtpCodeRequest`, réponses `OtpLocked` (heure de déblocage ?) ;
  - chaque code de la table §3.4 existe-t-il tel quel (`MFA_REQUIRED`, `MFA_ENROLLMENT_REQUIRED`,
    `STEP_UP_REQUIRED`, `OTP_LOCKED`, `BILLING_*`…) ; liste exhaustive des codes à mapper ;
  - comment une opération ⚿ est repérable par programme (texte « Sensitive » dans la description, extension
    `x-…` ?) — décider comment l'interface les signale (§4.3) ;
  - `/account/deletion` (demande et confirmation par jeton) pour `/compte/supprimer`.
- Recenser les liens d'e-mails réellement émis par le backend (`MailTemplates`, `Outbox.Template`) et leurs
  chemins : la liste du §1 / §2.2 est-elle complète ?
- Vérifier ce qu'offre Angular 22 installé (`httpResource`, intercepteurs fonctionnels, `withFetch` en pré-rendu)
  et comment Analog pré-rend une route enfant et une route paramétrée (`/admin/utilisateurs/:id` : coquille
  unique ? pas de pré-rendu + règle Caddy ?) — proposer la solution pour les routes à paramètre.
- Vérifier les dépendances envisagées, leur version, leur taille et leur licence : `openapi-typescript` (dev),
  `uPlot` (§5.1), une bibliothèque de **QR code** pour `otpauthUri` (ex. `qrcode-generator`, MIT, sans dépendance —
  ou génération SVG maison), **Playwright** (dev, e2e locaux §8). Aucune autre.
- Regarder comment Simple Analytics est inclus (`index.html`) et si `data-ignore-pages` suffit pour exclure
  `/compte/*` et `/admin/*`.
- Mesurer le bundle initial actuel (référence pour le budget de 150 ko, §8).

Livrable : un rapport court (écarts spec ↔ API, décisions proposées, dépendances validées) ; proposer les
corrections de `SPEC-00-socle.md` qui en découlent pour la phase 1.

## Phase 1 — Types générés et couche d'accès à l'API (§3)

But : un accès à l'API typé et uniforme, sur lequel tout le reste s'appuie.

À faire
- `openapi-typescript` (dev, épinglé) ; script `npm run api:types` qui génère `src/app/api/types/openapi.d.ts`
  depuis `../backend/src/main/resources/static/openapi.yaml` ; **job CI** (dans `ci.yaml`, job `frontend`) qui
  échoue si le fichier généré n'est pas à jour (§3.5).
- `src/app/api/http.ts` : wrapper autour de `HttpClient` — CSRF (reprendre la logique d'`AuthService`), timeout
  30 s, aucun retry, conversion de toute réponse d'erreur en `ApiError` (statut, `code`, `errors[]` par champ,
  `Retry-After`) depuis le `Problem` RFC 9457 ; erreur réseau et 5xx distinguées.
- Types nommés exposés par domaine (`type Account = components['schemas']['…']`) ; **remplacer** le type `Role`
  manuel par celui du contrat (ajoute `LLM_ROUTER`, `BACKUP_BETA`) et `Account.mfaRequired`.
- Services par domaine, sans logique d'écran (§3.2) — dans cette phase seulement ceux du lot F1 :
  `account.api.ts` (compte, mot de passe, suppression, appareils), `otp.api.ts`, `backup.api.ts` (déplacer
  l'existant). Les autres viendront avec leurs écrans.
- `auth-errors.ts` étendu en table **code → message** couvrant tous les codes relevés en phase 0 (§3.4), avec le
  décompte `Retry-After` pour 429 ; `applyServerErrors` branché sur `ApiError`.
- Migrer `AuthService` et les pages existantes sur ces services **sans changement visible**.

Critères d'acceptation
- `npm run api:types` est idempotent ; modifier le YAML sans régénérer fait échouer la CI.
- Aucun appel `HttpClient` direct hors de `src/app/api/` (vérifiable par `grep`).
- Connexion, inscription, mot de passe oublié, confirmation, `/autoriser`, appareils et sauvegardes fonctionnent
  comme avant.

Tests : conversion `Problem` → `ApiError` (cas : Problem complet, sans `code`, corps non JSON, réseau, 429 avec et
sans `Retry-After`), table des messages (chaque code connu a un message, code inconnu → message générique).

## Phase 2 — Coquille connectée et routes du compte (§2.1, §2.2, §4.1, §6)

But : l'espace client passe des fragments aux routes enfants, avec un gabarit et des états d'écran communs.

À faire
- `ea-app-shell` (variante client : onglets ; variante admin : barre latérale, tiroir sur mobile — la variante
  admin peut rester minimale ici, elle sert en phase 4), fil d'Ariane, zone d'alertes.
- `ea-tabs` lié au routeur (`role=tablist`, flèches / Home / End — reprendre `tabs.ts` et ses tests).
- `ea-skeleton`, `ea-empty`, `ea-error` (avec « Réessayer ») et le bandeau « service désactivé » (§6).
- Routes `/compte` (vue d'ensemble minimale : identité, rôles, liens vers les sous-écrans), `/compte/profil`
  (ex-onglet Facturation), `/compte/appareils`, `/compte/sauvegardes` ; pas de redirection des anciens fragments
  (§2.1).
- `authGuard` (session requise, sinon `/compte/connexion?retour=<chemin>` ; **retour restreint aux chemins
  internes**, validé par une fonction testée) ; état « vérification de session » pré-rendu sans données.
- État partagé `state/session` et `state/account-summary` (§3.3) : chargé une fois, invalidable.
- `noindex` sur `/compte/*` ; exclusion de Simple Analytics sur `/compte/*` et `/admin/*` (§4.4).

Critères d'acceptation
- Chaque route a son titre, ses métadonnées et survit à un rechargement et au bouton retour.
- Les anciens liens `/compte#…` aboutissent au bon écran.
- Une session expirée sur n'importe quel écran ramène à la connexion puis **au même écran**.
- `retour=https://ailleurs.example` ou `retour=//ailleurs` est ignoré.
- Le HTML pré-rendu de `/compte/*` ne contient aucune donnée de compte.

Tests : validation du paramètre `retour` (regex → obligatoire), `ea-tabs` (clavier).

## Phase 3 — Liens d'e-mails réparés (§1, §2.2)

But : plus aucun lien d'e-mail ne mène à une 404.

À faire
- `/compte/supprimer?token=` : page de confirmation (POST **au clic** uniquement, comme `/compte/confirmer`),
  rappel des conséquences, états jeton invalide / expiré / déjà utilisé, déconnexion et message final.
- `/compte/securite` : changement de mot de passe et **demande** de suppression du compte (via
  `ea-confirm-dialog`, saisie de confirmation) — sans les sessions (B8, lot F2).
- Écrans d'attente **honnêtes** pour les routes dont le contenu arrive en F2 / F3 : `/compte/abonnement`,
  `/compte/achats`, `/compte/factures`, `/compte/assistant-ia`, `/tarifs` (public,
  indexé) — titre, une phrase utile, lien vers ce qui existe déjà (contact, compte), état `ea-empty`. Aucun faux
  chiffre, aucune donnée inventée.
- Pas d'alias ni de redirection : les liens du backend pointent directement vers les nouvelles routes
  (`/compte/abonnement`, `/compte/sauvegardes`, `/compte/appareils`).
- Chaque lien relevé en phase 0 vérifié contre le build (`dist/analog/public/<route>/index.html` existe).

Critères d'acceptation
- Script ou test qui parcourt la liste des chemins émis par les e-mails (phase 0) et vérifie qu'ils sont tous
  pré-rendus.
- Suppression de compte de bout en bout sur la pile locale (lien de l'e-mail lu dans Mailpit / la sortie de
  l'outbox).

Tests : la vérification des chemins ci-dessus ; les fonctions de plus de 5 de complexité.

## Phase 4 — 2ᵉ facteur des administrateurs : connexion et inscription (§4.2, §2.3, §4.4)

But : un admin peut de nouveau accéder à `/admin/**`.

À faire
- Connexion : sur `{ mfaRequired: true }`, étape « Code de l'application » dans `/compte/connexion` ; champ
  6 chiffres (`inputmode="numeric"`, `autocomplete="one-time-code"`, collage avec espace accepté, soumission au
  6ᵉ chiffre), lien « Utiliser un code de secours » (format des codes de secours selon l'API) ; verrouillage
  (`429` / `OTP_LOCKED`) avec heure de déblocage et « un autre admin peut vous débloquer ».
- `adminGuard` : rôle `ADMIN`, état du facteur via `GET /auth/otp/status` ; sans facteur → `/admin/securite` ;
  sans rôle → page 403 sobre.
- `/admin/securite` : inscription (mot de passe, QR code de `otpauthUri` + secret en clair copiable, confirmation
  par un premier code), affichage **unique** des codes de secours (`ea-secret-once` : copie ou téléchargement
  obligatoire avant fermeture), annulation d'une inscription en cours, état du facteur.
- `/admin` : cockpit **minimal** dans `ea-app-shell` (variante admin) — menu des sections de §2.3 désactivées
  « à venir », état du facteur. Toute l'administration en **route paresseuse**.
- `401 MFA_REQUIRED` en cours de navigation (session vérifiée > 12 h) : retour à l'étape code puis à la page
  courante, sans la perdre.
- `Caddyfile` : `/admin/*` en `X-Frame-Options: DENY`, `frame-ancestors 'none'`, `Referrer-Policy: no-referrer`
  (§4.4) ; `noindex, nofollow`.

Critères d'acceptation (pile locale)
- Admin sans facteur : connexion → `/admin/securite` → inscription → accès à `/admin`.
- Admin avec facteur : mot de passe → code → `/admin` ; code de secours accepté une fois ; 5 échecs → message de
  verrouillage.
- Non-admin : aucun changement de parcours ; `/admin` → 403 sobre.
- Le secret TOTP et les codes de secours ne sont ni journalisés ni conservés après la fermeture de l'écran.
- Le bundle du site public ne contient aucun code de `/admin` (vérifié sur le build).

Tests : normalisation du code saisi (regex), `ea-secret-once`, logique de l'`adminGuard`, mapping
`MFA_REQUIRED` / `MFA_ENROLLMENT_REQUIRED`.

## Phase 5 — Re-vérification avant une action sensible ⚿ (§4.3)

But : toute action ⚿ de l'administration passe par un dialogue de code puis est rejouée.

À faire
- Intercepteur : sur `403 STEP_UP_REQUIRED`, ouvre `ea-stepup-dialog` (résumé de l'action, champ code, rappel
  « Tous les administrateurs sont prévenus par e-mail de cette action. »), `POST /auth/otp/step-up`, puis
  **rejoue la requête d'origine une seule fois** ; annulation → l'appel échoue proprement avec un message.
  Requêtes ⚿ concurrentes : un seul dialogue, toutes rejouées après succès.
- Bandeau « Actions sensibles déverrouillées · N min » pendant la validité (5 min), décompte, disparaît à
  l'expiration.
- Signalement des boutons ⚿ (icône cadenas + « Code requis ») selon la décision de la phase 0.
- Première action ⚿ branchée de bout en bout pour valider le mécanisme : la plus simple disponible (ex.
  `PUT /admin/users/{id}/backup-quota` depuis un écran technique minimal, ou réinitialisation du facteur d'un
  autre admin) — à choisir et justifier dans la PR.

Critères d'acceptation
- Action ⚿ sans re-vérification → dialogue → code juste → action effectuée, sans second clic.
- Code faux → message, dialogue reste ouvert ; verrouillage géré comme en phase 4.
- Deuxième action ⚿ dans les 5 min → pas de dialogue.
- Aucune requête non ⚿ n'est jamais rejouée.

Tests : intercepteur (rejeu unique, concurrence, annulation, erreur pendant le step-up), `ea-stepup-dialog`,
décompte du bandeau.

## Phase 6 — Composants de données et formats (§5, §7)

But : la boîte à outils des écrans F2 à F7, sans écran métier.

À faire
- Formats (fonctions pures, fuseau Europe/Paris) : dates (liste, détail, relatif < 7 j avec date exacte en
  info-bulle), montants (centimes et micro-euros → `fr-FR`, HT / TTC explicites, 2 ou 4 décimales), tokens
  (`1,2 M`, `340 k`).
- `ea-money`, `ea-status-badge` (libellé français + couleur + icône pour chaque statut du contrat), `ea-stat`
  (`tabular-nums`, variation signée et colorée), `ea-copy-field` (copier, « Copié » en `aria-live`, masquage),
  `ea-confirm-dialog` (si pas déjà fait en phase 3), `ea-timeline`.
- `ea-filter-bar` (préréglages de période, statut, recherche ; **état dans l'URL**) et `ea-data-table` (tri,
  filtres, pagination serveur ou curseur, colonnes masquables, lignes cliquables, cartes sous 768 px, export CSV
  quand l'API le fournit).
- Une page de démonstration **non publiée** (hors `routes.ts`, ou derrière `/admin`) pour la revue visuelle.

Critères d'acceptation
- Tous les composants utilisables au clavier, focus visible, contrastes AA en clair et en sombre.
- Les formats rendent exactement les exemples de §7.

Tests : formats (dates aux changements d'heure, arrondis, négatifs, zéro), sérialisation de l'état des filtres
dans l'URL, tri / pagination de `ea-data-table` si la logique dépasse le seuil.

## Phase 7 — Graphiques (§5.1)

À faire
- SVG maison : `ea-sparkline`, `ea-gauge` (segments empilés inclus + portefeuille, seuils 80 / 100 %, texte
  équivalent), `ea-chart-bar`.
- `ea-chart-line`, `ea-chart-stack` sur **uPlot** (épinglé), chargé paresseusement dans les seules routes
  `/admin/*`.
- Règles communes : axe des temps en heure de Paris, unité dans le titre, info-bulle au survol **et au clavier**,
  légende cliquable, palette lue dans les jetons CSS (sombre compris), motifs pour les séries comparées,
  **tableau équivalent dépliable** pour chaque graphique.

Critères d'acceptation
- uPlot absent du bundle du site public et de l'espace client (vérifié sur le build).
- Chaque graphique lisible sans la couleur et navigable au clavier.

Tests : calcul des segments et seuils de la jauge, échelles / bornes des graphiques maison.

## Phase 8 — Qualité : e2e, accessibilité, budget (§8)

À faire
- **Playwright** (dev, épinglé) contre la pile locale (`docker compose`, `FakeProvider`) : script
  `npm run e2e` ; parcours du lot F1 — connexion admin avec inscription TOTP puis code (secret lu dans la réponse
  d'inscription, code calculé dans le test), action ⚿, suppression de compte par le lien d'e-mail, redirections
  `/compte#…`, liens d'e-mails. Les parcours d'achat / facture / clé API de §8 seront ajoutés avec F2 / F3.
- Contrôle d'accessibilité automatisé (axe-core via Playwright, si validé en phase 0) sur les écrans du lot.
- Budget : vérification sur le build que le JS initial de l'espace client reste ≤ 150 ko compressés ; échec CI
  au-delà.
- Job CI (dans `ci.yaml` ou un workflow dédié) qui lance la pile et les e2e — à discuter dans la PR si le temps
  de CI devient excessif.

Critères d'acceptation
- `npm run e2e` vert en local depuis une pile neuve ; le README explique comment le lancer.
- Le budget est mesuré et affiché dans la PR.

---

## Suivi

Exécuté en une seule branche, `feat/front-socle`, un commit par phase (PR #136), à la demande.

| Phase | État | Écarts |
|---|---|---|
| 0 — Lecture et vérifications | fait (constats dans la PR) | — |
| 1 — Types générés et couche API | fait | `openapi-typescript` : peer TypeScript 5 levé par `overrides` ; `Problem.code` typé `string` (énumération du contrat incomplète) |
| 2 — Coquille et routes du compte | fait | sans redirection des anciens fragments (décision : pas de compatibilité) ; `state/account-summary` reporté au lot F2 (rien à résumer avant les abonnements) |
| 3 — Liens d'e-mails réparés | fait | sans alias : le backend envoie les nouvelles routes ; `/tarifs` en `noindex` tant que c'est un écran d'attente |
| 4 — 2ᵉ facteur admin : connexion et inscription | fait | — |
| 5 — Re-vérification ⚿ | fait | la connexion par code vaut re-vérification 5 min (comportement serveur) : le bandeau le reflète |
| 6 — Composants de données et formats | fait | export CSV : lien vers l'export de l'API (`exportHref`), pas de CSV généré dans le navigateur |
| 7 — Graphiques | fait | `ea-chart-line` et `ea-chart-stack` réunis en `ea-time-chart` (`stacked`) |
| 8 — e2e, accessibilité, budget | fait | axe limité à `main` (défauts antérieurs de l'en-tête et du pied) ; e2e hors CI pour l'instant (pile complète + Garage + navigateur), budget en CI |
