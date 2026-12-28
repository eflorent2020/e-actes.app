# Frontend — socle commun (espace client et administration)

Spécification technique transverse des deux interfaces connectées d'alex-app.fr : l'**espace client**
([SPEC-10-espace-client.md](SPEC-10-espace-client.md)) et l'**administration**
([SPEC-20-administration.md](SPEC-20-administration.md)). Contrat de l'API :
`backend/src/main/resources/static/openapi.yaml` (171 chemins, 202 opérations, OpenAPI 3.1 validé en CI).
Conceptions métier : `backend/CONCEPTION-model-router.md`, `backend/CONCEPTION-facturation.md`,
`backend/CONCEPTION-admin-otp.md`.

---

## 1. Constat : ce qui existe (release 1.11.0)

| Domaine | Existant | Manque |
|---|---|---|
| Authentification | connexion, inscription, confirmation d'e-mail, mot de passe oublié / nouveau, consentement `/autoriser` | **2ᵉ facteur des admins** (`mfaRequired`, `/auth/otp/*`) : un admin ne peut plus rien faire sur `/admin/**` sans lui |
| Compte | `/compte` en 3 onglets : Facturation (profil), Appareils, Sauvegardes | mot de passe, suppression du compte, abonnements, factures, assistant IA, clés API, crédits, droits |
| Liens des e-mails | `/compte/confirmer`, `/compte/nouveau-mot-de-passe`, `/compte` | **cassés** : `/compte/supprimer` (CONFIRM_DELETION), `/compte/abonnements` (12 modèles), `/compte/assistant-ia` (6), `/compte/factures` (3), `/compte/achats` (3), `/offres` (3) |
| Vente | pages marketing (`/fonctionnalites`, `/assistant-ia`…) | page de vente `/offres` (catalogue public `GET /billing/catalog`) |
| Administration | **aucune interface** (tout passe aujourd'hui par l'API ou le SQL) | toute la console |
| Types | `Role = USER \| ADMIN \| CUSTOMER \| FREEBIE` | `LLM_ROUTER`, `BACKUP_BETA` ; `Account.mfaRequired` |

Priorité absolue du lot 1 : les **liens d'e-mails cassés** et le **2ᵉ facteur admin** (sans lui l'admin est bloqué
depuis la 1.11.0).

---

## 2. Architecture de l'information et routes

Le site est pré-rendu (AnalogJS) et servi statiquement par Caddy : **chaque route doit figurer dans
`src/app/routes.ts`**, sinon 404. Les pages connectées sont pré-rendues en « coquille » (état *vérification de
session*) puis hydratées ; aucune donnée personnelle dans le HTML pré-rendu.

### 2.1 Décision : des routes, plus des fragments

Les onglets actuels (`/compte#appareils`) deviennent des **routes enfants** : les e-mails envoient des chemins
(`/compte/factures`), le bouton retour du navigateur fonctionne, chaque écran a son titre et ses métadonnées.
Pas de compatibilité avec les anciennes adresses (`/compte#appareils`, `/compte/abonnements`) : le backend envoie
directement les nouvelles routes (`/compte/abonnement`, `/compte/sauvegardes`, `/compte/appareils`).

### 2.2 Espace client (`/compte/…`, `noindex`)

| Route | Écran | Lien d'e-mail entrant |
|---|---|---|
| `/compte` | **Vue d'ensemble** (tableau de bord du compte) | VERIFY_EMAIL (après confirmation) |
| `/compte/abonnement` | Offre, essai, changement de niveau, portail | BILLING_TRIAL_*, SUBSCRIPTION_*, PLAN_CHANGE, PAYMENT_FAILED/PAST_DUE |
| `/compte/achats` | Commandes ponctuelles (recharges), retour de paiement `?commande=` | BILLING_PAYMENT_FAILED (commande) |
| `/compte/factures` | Factures et avoirs | BILLING_ORDER_PAID, INVOICE_ISSUED, REFUND_ISSUED, SUBSCRIPTION_RENEWED |
| `/compte/assistant-ia` | Assistant IA : consommation, crédits, clés API, configuration Copilot | LLM_* (budget, crédits, clé créée, accès terminé) |
| `/compte/appareils` | Applications de bureau reliées | DEVICE_REVOKED |
| `/compte/sauvegardes` | Sauvegarde chiffrée | BACKUP_* |
| `/compte/profil` | Identité de facturation (ex-onglet Facturation) | — |
| `/compte/securite` | Mot de passe, sessions, suppression du compte | PASSWORD_CHANGED |
| `/compte/supprimer?token=` | Confirmation de suppression (POST au clic) | CONFIRM_DELETION |
| `/offres` (public, indexé) | Page de vente : 2 offres + essai + recharge | BILLING_SUBSCRIPTION_ENDED, BACKUP_RETENTION_*, BACKUP_ERASED |

### 2.3 Administration (`/admin/…`, `noindex, nofollow`, interdite en frame)

| Route | Écran |
|---|---|
| `/admin` | Cockpit (synthèse, alertes, tâches à faire) |
| `/admin/securite` | Mon second facteur (inscription, codes de secours) |
| `/admin/utilisateurs`, `/admin/utilisateurs/:id` | Liste, fiche 360° d'un compte |
| `/admin/finance` | Tableau de bord financier |
| `/admin/engagement` | Tableau de bord d'engagement (Simple Analytics + entonnoir interne) |
| `/admin/ia/consommation` | Tokens et coûts par client, par modèle, par jour |
| `/admin/ia/performances` | Temps de réponse et fiabilité par route |
| `/admin/ia/routes` | Routes (modèles), priorités, marges, prix, tests |
| `/admin/ia/fournisseurs`, `/admin/ia/fournisseurs/:id` | Fournisseurs et leurs clés |
| `/admin/ia/offres` | Offres IA (plans) et IA offertes |
| `/admin/ia/credits` | Crédits non consommés, grand livre, contrôle |
| `/admin/catalogue` | Produits et prix |
| `/admin/abonnements`, `/admin/essais` | Abonnements, essais consommés |
| `/admin/commandes`, `/admin/commandes/:id` | Commandes, remboursements |
| `/admin/factures` | Factures, avoirs, export, numérotation |
| `/admin/paiements` | Événements du prestataire, rejeu, santé |
| `/admin/vendeur` | Identité du vendeur, spécimen |
| `/admin/facturation-electronique` | Plateforme agréée |
| `/admin/reglages` | Réglages d'exploitation (`app_setting`) |
| `/admin/journal` | Journal d'administration |

---

## 3. Couche d'accès à l'API

### 3.1 Principes (inchangés)

- Same-origin `/api/...`, cookie de session `HttpOnly` `__Host-alex_session` ; **aucun jeton en JavaScript**.
- CSRF : cookie `XSRF-TOKEN` lu, en-tête `X-XSRF-TOKEN` sur chaque écriture (déjà dans `AuthService`).
- Erreurs : RFC 9457 (`Problem` : `code` stable, `errors[]` par champ) → `applyServerErrors` existant pour les
  formulaires, `authErrorMessage` étendu à tous les codes (table §3.4).

### 3.2 Organisation du code

```
src/app/
  api/                       un service par domaine, fonctions typées, aucune logique d'écran
    http.ts                  wrapper HttpClient : CSRF, Problem → ApiError, retry 0, timeout 30 s
    account.api.ts           /account, /account/password, /account/deletion, /account/devices
    billing.api.ts           /billing/catalog, /account/billing/*
    llm.api.ts               /account/llm/*, /llm/v1/usage (non : réservé aux clés), voir §3.3
    backup.api.ts            /account/backup (existant)
    otp.api.ts               /auth/otp/*
    admin/
      users.api.ts  catalog.api.ts  subscriptions.api.ts  orders.api.ts  invoices.api.ts
      payments.api.ts  seller.api.ts  einvoicing.api.ts  llm-config.api.ts  llm-usage.api.ts
      llm-credits.api.ts  settings.api.ts  events.api.ts  analytics.api.ts
  api/types/                 types générés depuis openapi.yaml (§3.5)
  state/                     signaux partagés : session, compte, résumé du compte
  ui/                        composants (§5)
  pages/compte/…  pages/admin/…
```

### 3.3 Chargement et cache

- **Signaux Angular** (`signal`, `computed`, `resource()`/`httpResource()` d'Angular 22) ; pas de store global.
- Chaque écran déclare ses ressources ; rechargement explicite après une écriture (pas de cache implicite).
- `AccountSummary` (état partagé de l'espace client) : `GET /account` + `GET /account/billing/subscriptions` +
  `GET /account/billing/entitlements`, chargé une fois par session, invalidé après toute action d'abonnement.
- **Polling** borné et visible :
  - retour de paiement : `GET /account/billing/orders/{id}` toutes les 2 s, 60 s max, puis message « paiement en
    cours de confirmation, nous vous écrivons » ;
  - sauvegarde (existant) ;
  - santé des routes (admin) : 30 s quand l'onglet est visible (`document.visibilityState`).

### 3.4 Codes d'erreur → message (extrait à compléter dans `auth-errors.ts`)

| Code | Message utilisateur |
|---|---|
| `BILLING_PROFILE_REQUIRED` | « Renseignez d'abord l'identité de facturation (raison sociale, adresse, SIREN). » + lien `/compte/profil?retour=…` |
| `BILLING_NOT_CONFIGURED` / `BILLING_DISABLED` | « Les souscriptions ouvrent bientôt. » (jamais d'erreur technique) |
| `ALREADY_SUBSCRIBED` | « Vous avez déjà une offre : changez de niveau depuis votre abonnement. » |
| `TRIAL_ALREADY_USED` | « Votre cabinet a déjà bénéficié de l'essai ; vous pouvez souscrire directement. » |
| `NOT_ELIGIBLE`, `AI_PLAN_REQUIRED`, `TOP_UP_NOT_ALLOWED` | « Cette recharge demande l'offre avec IA. » |
| `TOO_MANY_PENDING` | « Plusieurs paiements sont déjà en attente : terminez-les ou patientez 24 h. » |
| `MFA_REQUIRED` (401) | redirection vers l'étape « code » (§4.2) |
| `MFA_ENROLLMENT_REQUIRED` (403) | redirection `/admin/securite` |
| `STEP_UP_REQUIRED` (403) | dialogue de re-vérification (§4.3), puis rejoue la requête |
| `MANAGED_ROLE` | « Ce rôle dépend d'un produit : accordez le produit (onglet Droits). » |
| `IN_USE` | « Utilisé : désactivez-le plutôt que de le supprimer. » |
| 429 (`Retry-After`) | « Trop d'essais, réessayez dans N s. » avec décompte |

### 3.5 Types générés

`openapi-typescript` (dépendance de dev, version épinglée) génère `src/app/api/types/openapi.d.ts` depuis le
YAML du backend (`npm run api:types`, vérifié en CI : le fichier généré doit être à jour). Les services exposent
des types nommés (`type Subscription = components['schemas']['BillingSubscription']`). Corrige au passage le
type `Role` incomplet.

---

## 4. Authentification et sécurité côté interface

### 4.1 Garde de route

- `authGuard` : session requise, sinon `/compte/connexion?retour=<url>` (retour restreint aux chemins internes).
- `adminGuard` : rôle `ADMIN` ; sinon page 403 sobre. Vérifie aussi l'état du 2ᵉ facteur (`GET /auth/otp/status`).
- Les gardes n'apportent **aucune sécurité** (le serveur décide) : elles évitent seulement un écran vide.

### 4.2 Connexion d'un administrateur (2ᵉ facteur, `CONCEPTION-admin-otp.md`)

```
/compte/connexion ── POST /auth/login ──► { mfaRequired: true } ──► étape « Code de l'application »
                                         │                          POST /auth/otp/verify {code}
                                         │                          (ou « Utiliser un code de secours »)
                                         └─ admin sans facteur ─► /admin/securite (inscription obligatoire)
```

- Champ code : 6 chiffres, `inputmode="numeric"`, `autocomplete="one-time-code"`, collage d'un code avec espace
  accepté, soumission automatique au 6ᵉ chiffre.
- Verrouillage (`429` / `OTP_LOCKED`) : message avec l'heure de déblocage et « un autre admin peut vous débloquer ».
- Session vérifiée valable 12 h : à l'expiration, `401 MFA_REQUIRED` → même étape, sans perdre la page.

### 4.3 Re-vérification avant une action sensible (⚿)

- Les opérations marquées ⚿ dans l'OpenAPI (« Sensitive ») sont signalées dans l'interface par une **icône
  cadenas** sur le bouton et le libellé « Code requis ».
- Au `403 STEP_UP_REQUIRED` : dialogue modal « Confirmez avec votre application » (résumé de l'action, champ code),
  `POST /auth/otp/step-up`, puis la requête est **rejouée automatiquement** (intercepteur). La re-vérification vaut
  5 min : un bandeau discret « Actions sensibles déverrouillées · 4 min » évite de redemander pour une série.
- Rappel affiché : « Tous les administrateurs sont prévenus par e-mail de cette action. »

### 4.4 En-têtes et isolation

- `/admin/*` : `X-Frame-Options: DENY`, `Content-Security-Policy: frame-ancestors 'none'` (comme `/autoriser`),
  `Referrer-Policy: no-referrer` (Caddyfile du frontend).
- **Simple Analytics exclu** des pages `/compte/*` et `/admin/*` (pas de mesure d'audience sur des pages
  personnelles ; `data-ignore-pages` du script).
- Aucune donnée personnelle dans les URL (pas d'e-mail en paramètre ; les identifiants techniques UUID sont admis).

---

## 5. Système de composants

Réutilise les styles existants (`base`, `layout`, `components`, `brand` : jetons `--brand-*`, `--ink-*`, `--line`,
`--danger`, `--fs-*`). Nouveaux composants (préfixe `ea-`), chacun accessible clavier et testé quand il porte de
la logique (règle `AGENT.md`) :

| Composant | Usage | Points clés |
|---|---|---|
| `ea-app-shell` | gabarit connecté : barre latérale (admin) ou onglets (client), fil d'Ariane, zone d'alertes | sur mobile la barre latérale devient un tiroir |
| `ea-tabs` (route) | onglets du compte, liés au routeur | `role=tablist`, flèches/Home/End (reprend `tabs.ts`) |
| `ea-stat` | tuile indicateur : valeur, unité, variation, sparkline | valeur en `tabular-nums` ; variation colorée **et** signée (+/−) |
| `ea-gauge` | jauge de budget (inclus + portefeuille) | segments empilés, seuils 80/100 %, texte équivalent pour lecteur d'écran |
| `ea-data-table` | tableaux admin | tri, filtres en tête, pagination serveur ou curseur, colonnes masquables, export CSV quand l'API l'offre, lignes cliquables vers la fiche |
| `ea-filter-bar` | période (préréglages : 7 j, 30 j, mois en cours, mois précédent, 12 mois, personnalisée), statut, recherche | état reflété dans l'URL (partageable) |
| `ea-money` | montants | entrée en centimes ou micro-euros, sortie `fr-FR` ; HT/TTC explicite ; micro-euros affichés à 2 décimales sauf détail (4) |
| `ea-status-badge` | statuts (`ACTIVE`, `TRIALING`, `PAST_DUE`, `PAID`, `QUARANTINE`…) | libellé français, couleur + icône (jamais la couleur seule) |
| `ea-copy-field` | valeur copiable (clé API, URL de base, modèle) | bouton copier, retour « Copié », masquage optionnel (`•••`), jamais journalisé |
| `ea-secret-once` | affichage unique d'une clé | §SPEC-10 4.4 : copie obligatoire avant fermeture, avertissement |
| `ea-confirm-dialog` | confirmation d'action destructive | rappelle l'objet et la conséquence ; saisie du nom pour les suppressions irréversibles |
| `ea-stepup-dialog` | code TOTP avant ⚿ | §4.3 |
| `ea-empty`, `ea-error`, `ea-skeleton` | états vides, erreurs, chargement | chaque écran les définit (§6) |
| `ea-chart-line`, `ea-chart-bar`, `ea-chart-stack`, `ea-sparkline` | graphiques | §5.1 |
| `ea-timeline` | historique (commande, abonnement, grand livre) | événements datés, acteur |

### 5.1 Graphiques

- **Décision** : composants SVG maison pour sparklines, jauges et barres (aucune dépendance) ; **uPlot** (≈ 45 ko,
  MIT, version épinglée) pour les séries temporelles denses de l'administration (latences, tokens par jour),
  chargé **paresseusement** dans les seules routes `/admin/*`.
- Règles : axe des temps en heure de Paris ; unités dans le titre (« € HT », « tokens », « ms ») ; info-bulle au
  survol et au clavier ; légende cliquable (masquer une série) ; palette accessible (contraste ≥ 3:1, motifs pour
  les séries comparées) ; chaque graphique a un **tableau équivalent** dépliable (accessibilité, export).
- Mode sombre : les graphiques lisent les jetons CSS.

---

## 6. États d'écran (obligatoires pour chaque écran)

| État | Rendu |
|---|---|
| Vérification de session (pré-rendu) | squelette sobre, aucun chiffre |
| Chargement | `ea-skeleton` à la forme du contenu, jamais un spinner seul plus de 300 ms |
| Vide | message utile + action (« Aucune facture pour l'instant. Elles apparaissent ici dès votre premier paiement. ») |
| Erreur réseau / 5xx | `ea-error` avec « Réessayer » ; la page reste utilisable |
| Droit absent | explication + action commerciale (`/offres`) plutôt qu'un 403 brut |
| Service désactivé (`503 BILLING_DISABLED`, `LLM_DISABLED`) | bandeau informatif, actions désactivées avec la raison |

---

## 7. Formats et rédaction

- Français, vouvoiement, phrases courtes, verbes d'action sur les boutons (« Télécharger la facture »).
- Dates : `28 déc. 2026` (listes), `28/12/2026 à 15:04` (détail), relatif pour < 7 jours (« il y a 3 h ») avec la
  date exacte en info-bulle. Fuseau Europe/Paris partout.
- Montants : `49,00 € HT` · `58,80 € TTC` ; crédits IA en euros (`12,34 €`), micro-euros jamais affichés bruts.
- Tokens : `1,2 M`, `340 k` (avec le nombre exact en info-bulle).
- Ne jamais afficher au client : prix d'achat, marge, taux de change, clé ou identifiant interne d'un fournisseur,
  identifiants du prestataire de paiement (règles du backend, à respecter aussi dans l'interface).

---

## 8. Accessibilité, performance, qualité

- **RGAA / WCAG 2.2 AA** : navigation clavier complète, focus visible, `aria-live` pour les retours d'action
  (« Clé copiée », « Paiement confirmé »), contrastes, cibles ≥ 44 px sur mobile, pas d'information par la seule
  couleur, tableaux avec en-têtes, graphiques avec tableau équivalent.
- **Responsive** : l'espace client est conçu mobile d'abord (consultation de factures, consommation) ; la console
  admin vise ≥ 1280 px mais reste consultable sur tablette (tableaux en cartes sous 768 px).
- **Performance** : code de l'administration dans des routes paresseuses (le site public n'en charge rien) ;
  budget JS initial de l'espace client ≤ 150 ko compressés ; uPlot uniquement en admin.
- **Tests** (règle `AGENT.md` : complexité > 5 ou regex) : fonctions pures de formatage, de calcul de jauges, de
  tri/filtre, de mapping d'erreurs ; tests de composants pour `ea-secret-once`, `ea-stepup-dialog`,
  l'intercepteur de re-vérification ; parcours e2e (Playwright, contre la pile locale avec le `FakeProvider`) :
  souscription avec essai, achat de recharge, téléchargement de facture, création et copie d'une clé, connexion
  admin avec TOTP, action ⚿.

---

## 9. Compléments backend nécessaires

Points relevés en couvrant l'API (à traiter dans le backend, en parallèle du lot frontend concerné) :

| # | Besoin | Proposition | Écran |
|---|---|---|---|
| B1 | Fiche d'un utilisateur en un appel | `GET /admin/users/{id}` (aujourd'hui seule la liste existe) : compte, rôles, profil, état OTP, dernier accès | Fiche 360° |
| B2 | Temps de réponse par route dans le temps | `GET /admin/llm/latency?from&to&bucket=hour\|day&route=` → par route et créneau : p50/p95/p99 du premier octet et de la durée, nombre, taux d'erreur, taux de bascule (depuis `llm_usage.latency_first_byte_ms`, `duration_ms`, `status`, `attempts`) | Performances IA |
| B3 | Tokens par client et par jour | `GET /admin/llm/usage?groupBy=user,day` (deux dimensions) ou `…/timeseries?groupBy=user&top=10` | Consommation IA |
| B4 | Engagement produit | `GET /admin/metrics/engagement?from&to` : inscriptions, e-mails confirmés, profils remplis, essais démarrés / convertis, appareils reliés, comptes actifs IA (≥ 1 requête), sauvegardes actives, rétention à 30/90 j | Engagement |
| B5 | Audience du site | `GET /admin/analytics/site?from&to` : relais serveur de l'API Simple Analytics (clé `ALEX_SIMPLEANALYTICS_API_KEY` côté serveur, jamais dans le navigateur ; cache 10 min) : visiteurs, pages vues, pages, référents, pays, série journalière | Engagement |
| B6 | Recherche d'utilisateurs enrichie | filtres `GET /admin/users?q&role&status=subscribed\|trial\|past_due\|ai\|byok&sort=lastLogin` | Liste des utilisateurs |
| B7 | Archive des factures | `GET /admin/billing/invoices/export.zip?from&to` (PDF + CSV) pour l'expert-comptable | Factures |
| B8 | Sessions du compte | `GET /account/sessions`, `DELETE /account/sessions/{id}` (« se déconnecter partout ») | Sécurité du compte |
| B9 | Rappel de configuration Copilot | `GET /account/llm/config` (URL de base, modèle par défaut, routes visibles avec région) — même contenu que `/desktop/llm/v1/config`, pour la session du site | Assistant IA |

Chaque ajout suit les règles du backend : OpenAPI mis à jour, `SpecContractTests`, aucune donnée interne exposée
au client.

---

## 10. Lots de livraison

| Lot | Contenu | Dépend de |
|---|---|---|
| F1 | Socle (§3–§6), routes du compte, liens d'e-mails réparés (`/compte/supprimer`, liens du backend mis à jour), **2ᵉ facteur admin** (connexion, `/admin/securite`, re-vérification) | — |
| F2 | Espace client : vue d'ensemble, abonnement, achats, factures, sécurité, `/offres` | F1 |
| F3 | Espace client : assistant IA (consommation, crédits, clés, Copilot) | F1, B9 |
| F4 | Admin : cockpit, utilisateurs (liste + fiche 360°), journal, réglages | F1, B1, B6 |
| F5 | Admin : IA (routes, fournisseurs et clés, offres, crédits, consommation, performances) | F4, B2, B3 |
| F6 | Admin : facturation (catalogue, abonnements, essais, commandes, factures, paiements, vendeur, plateforme) et finance | F4, B7 |
| F7 | Admin : engagement | F4, B4, B5 |
