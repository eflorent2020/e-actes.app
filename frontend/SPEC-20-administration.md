# Frontend — console d'administration (`/admin`)

Spécification fonctionnelle et technique de la console d'administration d'alex-app.fr. Socle commun (routes,
couche API, 2ᵉ facteur et re-vérification, composants, graphiques, états) : [SPEC-00-socle.md](SPEC-00-socle.md).

**Existant : aucun écran.** Toute l'administration passe aujourd'hui par l'API (Swagger) ou le SQL. Depuis la 1.11.0,
chaque route `/admin/**` exige le 2ᵉ facteur TOTP : la console commence donc par l'inscription OTP.

Utilisateurs : 1 à 3 administrateurs (fondateur, associé, éventuellement un comptable en lecture). Usages :
- **quotidien** (2 min) : tout va bien ? alertes, impayés, routes IA en panne, événements de paiement en échec ;
- **hebdomadaire** : finance, consommation, engagement ;
- **ponctuel** : un client appelle (fiche 360°), régler un produit, une marge, une clé de fournisseur, un geste
  commercial.

Principes UX : **cockpit d'abord** (ce qui demande une action), **fiche 360° d'un client** (tout sur une page, sans
chercher dans 10 menus), **actions sensibles visibles** (cadenas ⚿, re-vérification fluide), **rien d'irréversible
sans confirmation explicite**, **historique jamais modifié** (corrections par avoir ou mouvement tracé : l'interface
n'offre jamais de « modifier » sur une facture, un mouvement de crédits ou un événement).

---

## 1. Navigation

Barre latérale gauche, repliable, groupée :

```
◉ Cockpit
CLIENTS
  Utilisateurs
  Abonnements · Essais
  Commandes
IA
  Consommation
  Performances
  Routes et marges
  Fournisseurs et clés
  Offres IA · IA offertes
  Crédits
FACTURATION
  Finance
  Catalogue
  Factures
  Paiements
  Vendeur
  Facturation électronique
CROISSANCE
  Engagement
SYSTÈME
  Réglages
  Journal
  Mon second facteur
```

- En haut : recherche globale (⌘K / Ctrl K) : e-mail, SIREN, numéro de facture, identifiant de commande ou
  d'abonnement → fiche correspondante.
- Bandeau d'état permanent : environnement (PRODUCTION en rouge), prestataire de paiement (`fake`/`stripe`/
  `désactivé`, mode `test`/`live`), « Actions sensibles déverrouillées · 4 min ».
- Badges dans le menu : nombre d'événements de paiement en échec, routes en quarantaine, impayés.

---

## 2. Mon second facteur (`/admin/securite`) — lot F1, prioritaire

### 2.1 Inscription (première connexion d'un admin, ou remplacement)

1. Mot de passe (`POST /auth/otp/enroll {password}`) → `{otpauthUri, secretBase32, expiresAt}`.
2. **QR code** généré **dans le navigateur** depuis `otpauthUri` (bibliothèque locale `qrcode-generator`, MIT,
   épinglée ; jamais de service externe : le secret ne quitte pas la page) + le secret en clair groupé par 4
   (`ABCD EFGH …`) pour une saisie manuelle, bouton copier.
3. Applications conseillées (Aegis, Google Authenticator, 1Password, Bitwarden…), rappel de l'heure du téléphone.
4. Code à 6 chiffres (`POST /auth/otp/enroll/confirm {code}`) → **10 codes de secours** affichés **une fois**
   (`ea-secret-once` en liste) : Copier, Télécharger (.txt), Imprimer ; case « Je les ai rangés » obligatoire.
5. Décompte jusqu'à `expiresAt` ; « Annuler » (`DELETE /auth/otp/enroll`).

### 2.2 État

`GET /auth/otp/status` : inscrit depuis, session vérifiée jusqu'à, re-vérification valable jusqu'à, codes de secours
restants (alerte sous 3) → « Générer de nouveaux codes » (`POST /auth/otp/recovery-codes`, code requis).
« Remplacer mon application » (nouvelle inscription).

### 2.3 Autres administrateurs

Dans la fiche utilisateur d'un admin (§4.2, onglet Sécurité) : état de son facteur (`GET /admin/users/{id}/otp`),
« Débloquer » après trop d'essais ⚿ (`POST …/otp/unlock`), « Réinitialiser son facteur perdu » ⚿
(`DELETE …/otp`, motif obligatoire, e-mail à tous les admins).

---

## 3. Cockpit (`/admin`)

Une page, sans défilement sur un écran 1440×900, en trois bandes :

**À traiter maintenant** (cartes rouges/orange, chacune avec le bouton qui résout) :
- événements de paiement `FAILED` (→ Paiements, « Rejouer ») ;
- abonnements `PAST_DUE` dont la grâce finit sous 3 jours ;
- litiges ouverts (commandes `DISPUTED`) ;
- routes ou clés de fournisseur en quarantaine, aucune route disponible (→ Performances) ;
- écart du grand livre des crédits (`GET /admin/llm/credits/check` non vide) ;
- trou de numérotation des factures (`GET /admin/billing/invoices/sequence-check`, `gaps > 0`) ;
- vendeur non configuré, prestataire en défaut (`POST /admin/billing/provider/test`) ;
- plateforme de facturation électronique absente à partir du 1er juin 2027.

**Indicateurs du mois** (`ea-stat` avec variation vs mois précédent et sparkline 12 mois) : CA HT, abonnés actifs
(dont essais), MRR, nouveaux comptes, coût d'achat IA, marge IA, requêtes IA, taux d'erreur IA.

**Activité récente** : dernières inscriptions, souscriptions, résiliations, actions admin (`/admin/events`).

API : `GET /admin/billing/dashboard`, `GET /admin/llm/dashboard`, `GET /admin/llm/health`,
`GET /admin/billing/events?status=FAILED`, `GET /admin/billing/subscriptions?status=PAST_DUE`,
`GET /admin/billing/orders?status=DISPUTED`, `GET /admin/llm/credits/check`,
`GET /admin/billing/invoices/sequence-check`, `GET /admin/events`, `GET /admin/users` (récents).

---

## 4. Clients

### 4.1 Liste des utilisateurs (`/admin/utilisateurs`)

`ea-data-table` sur `GET /admin/users?q&role&page&size` (pagination serveur) :

| Colonne | Source |
|---|---|
| E-mail (+ badge non confirmé, verrouillé) | users |
| Cabinet · SIREN | profil (B1/B6) |
| Rôles (puces : ADMIN, CUSTOMER, LLM_ROUTER, FREEBIE, BACKUP_BETA) | users |
| Offre / statut d'abonnement | B6 |
| IA : dépense du mois | B6 |
| Créé le · dernière connexion | users |

Filtres : rôle, statut (abonné, essai, impayé, IA, BYOK, sans offre — B6), recherche e-mail / SIREN. Tri par date de
création ou dernière connexion. Actions groupées : aucune (volontairement : chaque action sur un compte se fait
depuis sa fiche, avec son contexte). Export CSV de la vue.

### 4.2 Fiche 360° (`/admin/utilisateurs/:id`)

En-tête : e-mail, cabinet, SIREN, rôles, créé le, dernière connexion, état (confirmé, verrouillé), offre actuelle.
Actions rapides en haut : « Offrir l'IA », « Donner des crédits », « Accorder un produit ». Pas de « se connecter en
tant que » (usurpation d'identité exclue) : la fiche montre tout ce que voit le client.

Onglets :

| Onglet | Contenu | API |
|---|---|---|
| Résumé | tuiles : offre, IA du mois, crédits, sauvegarde, appareils ; dernières factures ; alertes envoyées | agrégat (B1) |
| Droits | droits actifs et passés (rôle, source abonnement/admin/historique, produit, échéance, motif, auteur) ; **Accorder un produit** ⚿ (produit, échéance, motif) ; **Retirer** ⚿ un droit manuel | `GET/POST /admin/users/{id}/entitlements`, `DELETE …/{entitlementId}` |
| Rôles | rôles non gérés seulement (ADMIN, FREEBIE, BACKUP_BETA) ⚿ ; les rôles gérés (CUSTOMER, LLM_ROUTER) sont grisés avec « dépend d'un produit → onglet Droits » | `PUT /admin/users/{id}/roles` |
| Abonnements | abonnements, statut, période, essai (prolonger ⚿), résilier (fin de période ou immédiat) ⚿ | `GET /admin/users/{id}/subscriptions`, `POST /admin/billing/subscriptions/{id}/cancel`, `…/extend-trial` |
| Commandes et factures | commandes (rembourser ⚿), factures (PDF, avoir ⚿) | `GET /admin/billing/orders?userId`, `GET /admin/billing/invoices?userId` |
| IA | **IA offerte** : offrir ⚿ (budget mensuel, échéance, crédits offerts en une action), modifier ⚿, arrêter ⚿ ; **limites propres** ⚿ (budget, requêtes/min, flux simultanés, UE seulement, suspension, note) ; consommation (périodes, requêtes conservées) ; **clés** (révoquer) ; **portefeuille** : lots, grand livre, **geste** ⚿ (montant, validité, motif, origine geste/compensation), **ajustement** ⚿ | `/admin/users/{id}/llm-offer`, `…/llm-limits`, `…/llm-usage`, `…/llm-keys`, `…/llm-wallet`, `…/llm-credits`, `…/llm-credits/adjust` |
| Sauvegarde | volume, quota (modifier ⚿), conservation après fin d'abonnement | `PUT /admin/users/{id}/backup-quota` |
| Sécurité | (admins) 2ᵉ facteur : état, débloquer ⚿, réinitialiser ⚿ | `/admin/users/{id}/otp` |
| Journal | actions admin concernant ce compte | `GET /admin/events?target=user:{id}` |

Formulaire « Offrir l'IA » (cas d'usage explicite : un confrère, un partenaire, un geste) : budget mensuel (préréglages
5 / 10 / 20 € ou libre), échéance (1 mois, 3 mois, date), crédits offerts en plus (facultatif), motif (obligatoire,
visible dans le journal). Aperçu de l'effet : « Rôle LLM_ROUTER ajouté, e-mail LLM_OFFER_GRANTED envoyé, coût
d'achat estimé au plus {budget / marge} € par mois. »

### 4.3 Abonnements et essais (`/admin/abonnements`, `/admin/essais`)

- Abonnements : `GET /admin/billing/subscriptions?status&product&userId` ; vues enregistrées : **Essais en cours**
  (tri par fin d'essai), **Fins d'essai sous 7 jours**, **Impayés**, **Résiliations programmées**, **Changements
  programmés** ; colonnes : client, offre, statut, période, essai, montant, prestataire (identifiant externe copiable,
  lien vers le tableau de bord Stripe en mode test/live).
- **Migrer les abonnés vers un nouveau prix** ⚿ (depuis le catalogue, §6.2).
- Essais : `GET /admin/billing/trials?siren` (SIREN, famille, compte, date, réinitialisé) ; « Autoriser un nouvel
  essai » ⚿ (motif obligatoire : `DELETE /admin/billing/trials/{id}`).

### 4.4 Commandes (`/admin/commandes`, `/admin/commandes/:id`)

Liste (`GET /admin/billing/orders?status&from&to&userId`) ; détail (`GET /admin/billing/orders/{id}`) : produit et
copie figée, acheteur figé, montants, remboursé, `ea-timeline` des événements de paiement, facture et avoirs.
**Rembourser** ⚿ : montant (défaut : tout le restant), motif, « forcer au-delà des crédits restants » (expliqué :
le portefeuille du client deviendra négatif) ; rappel « appliqué à la confirmation du prestataire, avoir automatique ».

---

## 5. IA

### 5.1 Consommation (`/admin/ia/consommation`) — « tokens par client ? » : oui

- Filtres : période, modèle, fournisseur, offre, client.
- **Tuiles** : requêtes, tokens entrée/sortie/raisonnement, coût d'achat, facturé, marge (€ et %), taux de bascule,
  comptes actifs.
- **Graphiques** :
  - tokens par jour, empilés par modèle (uPlot) ;
  - coût d'achat vs facturé par jour (marge = aire entre les deux) ;
  - **top 10 clients** (barres horizontales : facturé, coût, tokens) avec lien vers la fiche ;
  - répartition par offre (offert / essai / essentiel) : met en évidence le coût de l'IA offerte.
- **Tableau** pivot `groupBy = model | provider | plan | user | day` (`GET /admin/llm/usage?from&to&groupBy`),
  export CSV (`/admin/llm/usage.csv`). Deux dimensions (client × jour) : besoin B3 du socle.
- Alertes envoyées (`GET /admin/llm/alerts`) et **« M'envoyer les e-mails d'alerte »** pour relecture
  (`POST /admin/llm/alerts/test`).

### 5.2 Performances (`/admin/ia/performances`) — temps de réponse par LLM

- Pour chaque route (une ligne, petits multiples) : **délai jusqu'au premier octet** p50 / p95 et **durée totale**
  p50 / p95, par heure ou par jour (uPlot, échelle logarithmique optionnelle), nombre de requêtes, **taux d'erreur**,
  **taux de bascule** (requêtes servies par une autre route que demandée), part des usages estimés (fournisseur sans
  `usage` dans les flux).
- Seuils visuels : délai du premier octet des modèles de raisonnement (attendu long) distingué des modèles rapides
  (réglage par route, local au navigateur).
- **Santé en direct** (`GET /admin/llm/health`, rafraîchie 30 s) : état de chaque route et de chaque clé (échecs
  consécutifs, quarantaine jusqu'à, dernière erreur) ; actions « Remettre en service » (`POST …/health/reset`),
  « Tester » (`POST /admin/llm/models/{id}/test`, `…/test-all`).
- **Simulateur de routage** (`POST /admin/llm/routing/simulate`) : choisir un compte ou une offre et un modèle →
  routes essayées dans l'ordre et raisons des exclusions (zone, offre, contexte, quarantaine).
- API : B2 (`GET /admin/llm/latency`) pour les séries ; santé et tests existants.

### 5.3 Routes et marges (`/admin/ia/routes`) — « administration des produits et des marges LLM »

- **Liste ordonnée** (`GET /admin/llm/models`) : rang (1 = défaut), nom, fournisseur · zone, modèle chez le
  fournisseur, contexte, sortie max, **prix d'achat** (entrée / cache / sortie, devise), **marge**, **prix client**
  €/Mtok, raisonnement (autorisé / conseillé), offres autorisées, activée, santé.
- **Réordonner** par glisser-déposer (et au clavier : « monter / descendre ») → `PUT /admin/llm/models/priorities` ;
  « Mettre par défaut » (`PUT …/{id}/default`). Rappel : « La bascule automatique suit cet ordre. »
- **Éditeur de route** (création `POST`, modification `PATCH`) en panneau latéral : identité, fournisseur, modèle
  amont, limites, prix d'achat, marge, minimum facturé, raisonnement, paramètres supplémentaires, offres autorisées,
  cible de bascule. **Aperçu des prix en direct** (`GET /admin/llm/models/{id}/price-preview`) : prix client par offre,
  alerte « vendu à perte » si le facteur d'offre fait passer sous le coût.
- **Marge globale** ⚿ : « Appliquer ×1,30 à toutes les routes » ou à celles d'un fournisseur
  (`PATCH /admin/llm/models/margin`) avec tableau avant/après.
- **Taux de change** (`GET/POST /admin/llm/fx-rates`) : historique, ajout daté (jamais modifié) ; alerte si le dernier
  taux a plus de 30 jours.
- Supprimer une route jamais utilisée ; sinon « Désactiver » (`409 IN_USE` expliqué).

### 5.4 Fournisseurs et clés (`/admin/ia/fournisseurs`) — « gestion des clés LLM »

- Liste : fournisseur, entité légale, pays · zone, URL, conservation des données, stratégie de clé
  (priorité / alternance / collante), devise, délais, activé, nombre de clés actives, santé.
- Fiche fournisseur : réglages (`PATCH`), **Tester** (toutes les clés, modèles disponibles chez le fournisseur vs
  routes déclarées : `POST /admin/llm/providers/{id}/test`).
- **Clés** (`GET /admin/llm/providers/{id}/keys`) : libellé, rang, **4 derniers caractères**, limite/min, active,
  dernier usage, dernier échec, quarantaine. Jamais la clé.
  - **Ajouter** ⚿ : champ secret en écriture seule (`type=password`, pas d'autocomplétion, pas de copie retour),
    test immédiat proposé ;
  - **Remplacer le secret** ⚿ (rotation sans interruption, procédure guidée : ajouter → tester → passer au rang 1 →
    retirer l'ancienne) ;
  - rang, activation, **Retirer** ⚿ (refusé pour la dernière clé active d'un fournisseur activé : bouton désactivé
    avec la raison), **Tester**, **Remettre en service**.
- Rappel : 2 à 3 clés par fournisseur conseillées.

### 5.5 Offres IA et IA offertes (`/admin/ia/offres`)

- **Offres IA** (`/admin/llm/plans`) : code, nom, budget mensuel inclus, facteur de prix, requêtes/min, flux
  simultanés, taille max, UE seulement, seuils d'alerte ; produits qui y renvoient (suppression interdite dans ce cas).
- **IA offertes** (`GET /admin/llm/offers`) : bénéficiaires, budget, consommé du mois, **coût d'achat sans recette**,
  échéance, accordé par ; actions vers la fiche du client.

### 5.6 Crédits (`/admin/ia/credits`)

- Passif (`GET /admin/llm/credits/liability?month`) : par mois, crédits vendus, consommés, expirés, remboursés,
  restants (par origine) ; **produits constatés d'avance** (HT) pour la comptabilité.
- Contrôle des invariants (`GET /admin/llm/credits/check`) : vert « aucun écart » ou liste des écarts (compte, lot,
  enregistré vs grand livre) avec la consigne « rien n'est corrigé automatiquement : ajustement tracé dans la fiche
  du client ».

---

## 6. Facturation et finance

### 6.1 Finance (`/admin/finance`) — tableau de bord financier

Période (mois, trimestre, année, personnalisée) ; tout en **HT**.

| Bloc | Contenu | Source |
|---|---|---|
| Indicateurs | CA HT, **MRR** et **ARR** (abonnements actifs × prix mensuel), ARPA, abonnés actifs, essais en cours, **taux de conversion des essais**, **churn** du mois, impayés (montant et nombre), litiges, remboursements | `GET /admin/billing/dashboard` (+ calculs côté client à partir des abonnements) |
| CA par produit et par mois | barres empilées 12 mois ; tableau | `revenueByProductAndMonth` |
| Abonnés par produit | statut (essai / actif / impayé) | `subscribersByProduct` |
| Marge IA | facturé vs coût d'achat, IA offerte (coût sans recette) | `GET /admin/llm/dashboard`, `/admin/llm/usage` |
| Produits constatés d'avance | abonnements payés d'avance + crédits IA non consommés | `deferredRevenueHtCents` |
| Mouvements | MRR nouveau, expansion (montées), contraction (descentes), churn — cascade | dérivé des abonnements (amélioration : endpoint dédié) |

Export : factures CSV (`GET /admin/billing/invoices/export`) et archive (B7) pour l'expert-comptable, avec la
période déjà choisie.

### 6.2 Catalogue (`/admin/catalogue`) — produits et prix

- Liste des produits (`GET /admin/billing/products`) groupés par famille : code, nom, type (abonnement / ponctuel),
  niveau, ce qu'il déclenche (fulfillments, rôles accordés, config lisible : « 10 Go de sauvegarde · offre IA
  essentiel · essai : offre essai »), éligibilité, vendable, actif, abonnés.
- Éditeur de produit (création ⚿ `POST`, modification ⚿ `PATCH`) : le formulaire de `config` est **guidé par les
  fulfillments cochés** (sauvegarde → quota ; IA → offre et offre d'essai ; crédits → montant, validité, offres
  autorisées) au lieu d'un JSON brut ; erreurs de validation du backend affichées par champ.
- **Prix** : liste par produit (montant HT, TVA, TTC calculé, intervalle, essai, carte demandée, référence chez le
  prestataire, actif) ; **ajouter un prix** ⚿ (un prix ne change jamais : « nouveau tarif = nouveau prix ») ;
  activer/désactiver ⚿ ; **Contrôler chez le prestataire** (`POST /admin/billing/prices/{id}/check`, écarts listés) ;
  **Migrer les abonnés** ⚿ vers le nouveau prix à leur prochaine échéance (e-mail de préavis, nombre d'abonnés
  concernés affiché avant validation).
- Aperçu « tel qu'affiché sur /offres ».

### 6.3 Factures (`/admin/factures`)

- Liste (`GET /admin/billing/invoices?from&to&kind&userId`) : numéro, type, date, client (acheteur figé), HT/TVA/TTC,
  lien commande/abonnement, statut de transmission électronique.
- Détail : en-tête et lignes, PDF (`…/{id}.pdf`) ; **Émettre un avoir** ⚿ (montant TTC, motif ; plafond = ce que la
  facture contient encore).
- Contrôle de numérotation (`…/sequence-check`) : séries F/AV par année, « 0 trou » en vert.
- Export CSV (et archive B7). Aucun bouton « modifier » ni « supprimer ».

### 6.4 Paiements (`/admin/paiements`)

- Prestataire : état (`POST /admin/billing/provider/test` : clé, point d'événements, version d'API, types
  d'événements manquants).
- Événements (`GET /admin/billing/events?status&type&from&to`) : reçu le, type, normalisé, statut (traité / ignoré /
  en échec), raison ; détail avec la charge utile (JSON replié, données personnelles masquées par défaut) ;
  **Rejouer** (`POST …/{provider}/{eventId}/replay`).

### 6.5 Vendeur (`/admin/vendeur`)

Versions de l'identité (`GET /admin/billing/seller`) avec la version en vigueur ; **Nouvelle version** ⚿ (à partir
de maintenant ; les factures déjà émises gardent la leur) ; **Spécimen** (`POST …/seller/preview`, PDF dans une
visionneuse intégrée).

### 6.6 Facturation électronique (`/admin/facturation-electronique`)

Plateformes (`GET /admin/billing/einvoicing`) : créer, modifier (nom, URL, mode TEST/LIVE), **identifiants** ⚿ (écriture
seule), **Tester**, **Activer** ⚿ (une seule active). Rappel daté de l'obligation (émission au 1er septembre 2027).

---

## 7. Engagement (`/admin/engagement`)

Deux sources, deux sections, jamais mélangées :

### 7.1 Audience du site (Simple Analytics)

Via le relais serveur B5 (la clé d'API Simple Analytics reste sur le serveur) : visiteurs et pages vues par jour,
pages les plus vues (pages marketing et `/offres`), référents, pays, appareils. Respect de la vie privée : Simple
Analytics ne collecte pas de données personnelles et les pages `/compte/*` et `/admin/*` sont exclues de la mesure
(socle §4.4).

### 7.2 Usage du produit (données internes, B4)

- **Entonnoir** : visiteurs `/offres` (SA) → inscriptions → e-mail confirmé → profil de facturation rempli → essai
  démarré → converti → toujours abonné à 90 jours.
- **Activation** : comptes ayant relié un appareil, utilisé l'OCR/MCP (si exposé par les services), fait une requête
  IA, activé la sauvegarde.
- **Rétention** par cohorte mensuelle d'inscription (tableau de cohortes, % actifs IA ou sauvegarde par mois).
- **Engagement IA** : comptes actifs IA par jour/semaine, requêtes par compte actif, modèles les plus utilisés.

---

## 8. Système

### 8.1 Réglages (`/admin/reglages`)

`GET /admin/settings` : groupés par préfixe (`llm.*`, `billing.*`, `backup.*`) ; pour chacun : valeur, défaut,
bornes, description, auteur et date du dernier changement ; saisie typée (durée en « 14 j », « 10 min » convertie en
ISO-8601 ; entier borné) ; « Revenir au défaut » ; enregistrement groupé (`PATCH /admin/settings`) avec résumé des
changements avant validation.

### 8.2 Journal (`/admin/journal`)

`GET /admin/events?from&to&target` : date, admin, action, cible (lien), détail (avant/après, motif ; jamais de
secret). Filtres par admin, type d'action, cible. Export CSV.

---

## 9. Couverture de l'API d'administration

| API | Écran |
|---|---|
| `/auth/otp/*` | Mon second facteur, connexion |
| `/admin/users`, `/admin/users/{id}/roles`, `…/backup-quota`, `…/otp*` | Utilisateurs, fiche 360° |
| `/admin/users/{id}/entitlements*` | Fiche — Droits |
| `/admin/users/{id}/subscriptions`, `/admin/billing/subscriptions*`, `…/cancel`, `…/extend-trial` | Fiche — Abonnements, Abonnements |
| `/admin/billing/trials*` | Essais |
| `/admin/billing/orders*`, `…/refund` | Commandes, Fiche |
| `/admin/billing/invoices*`, `…/credit-note`, `…/export`, `…/sequence-check` | Factures, Fiche, Cockpit |
| `/admin/billing/products*`, `…/prices*`, `…/migrate-subscribers`, `/admin/billing/prices/{id}/check` | Catalogue |
| `/admin/billing/events*`, `…/replay`, `/admin/billing/provider/test` | Paiements, Cockpit |
| `/admin/billing/seller*` | Vendeur |
| `/admin/billing/einvoicing*` | Facturation électronique |
| `/admin/billing/dashboard` | Finance, Cockpit |
| `/admin/llm/providers*` (clés, tests, quarantaine) | Fournisseurs et clés |
| `/admin/llm/models*` (priorités, défaut, marge, aperçu des prix, tests, santé) | Routes et marges, Performances |
| `/admin/llm/plans*`, `/admin/llm/offers` | Offres IA |
| `/admin/llm/fx-rates` | Routes et marges |
| `/admin/llm/routing/simulate`, `/admin/llm/health` | Performances |
| `/admin/llm/usage*`, `/admin/llm/dashboard`, `/admin/llm/alerts*` | Consommation, Cockpit |
| `/admin/llm/credits/*` | Crédits, Cockpit |
| `/admin/users/{id}/llm-*` | Fiche — IA |
| `/admin/settings` | Réglages |
| `/admin/events` | Journal, Fiche — Journal |
| B1–B7 (socle §9) | Fiche 360°, Performances, Consommation, Engagement, Factures |

Toutes les opérations ⚿ de l'OpenAPI ont un bouton marqué d'un cadenas et passent par la re-vérification (socle
§4.3).
