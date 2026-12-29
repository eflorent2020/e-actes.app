# Frontend — espace client (`/compte`)

Spécification fonctionnelle et technique de l'espace client d'alex-app.fr. Socle commun (routes, API, composants,
états, accessibilité) : [SPEC-00-socle.md](SPEC-00-socle.md).

Utilisateur cible : un **avocat** (souvent seul ou en petit cabinet), peu disponible, à l'aise avec Obsidian mais pas
avec la facturation SaaS. Il vient sur son compte pour **quatre raisons**, par ordre de fréquence :

1. **Retrouver une facture** (pour son comptable) ;
2. **Comprendre sa consommation IA** (« pourquoi l'assistant me répond-il *crédits épuisés* ? ») et **recopier sa clé**
   dans Copilot ;
3. **Gérer son abonnement** (essai, passage à l'offre IA, résiliation) ;
4. **Gérer ses appareils et sa sauvegarde** (poste perdu, remplacement).

Chaque écran répond d'abord à la question la plus probable, en une phrase, avant le détail.

---

## 1. Navigation

Barre d'onglets (routes, §2.1 du socle), dans cet ordre :

| Onglet | Route | Badge |
|---|---|---|
| Vue d'ensemble | `/compte` | — |
| Assistant IA | `/compte/assistant-ia` | ⚠ si crédits < 10 % ou épuisés |
| Abonnement | `/compte/abonnement` | « Essai · J-12 », « Impayé » |
| Factures | `/compte/factures` | nombre de nouveaux documents depuis la dernière visite (local) |
| Appareils | `/compte/appareils` | — |
| Sauvegardes | `/compte/sauvegardes` | ⚠ si une confirmation attend |
| Profil | `/compte/profil` | ⚠ si l'identité de facturation manque |
| Sécurité | `/compte/securite` | — |

- Onglet **Assistant IA** visible pour tous : sans le rôle `LLM_ROUTER`, il présente le mode « votre propre clé »
  (BYOK) et l'offre IA (§4.1), jamais un écran vide.
- Sur mobile : onglets défilants horizontalement, l'onglet actif centré.
- L'en-tête du compte (existant) garde : e-mail, adresse confirmée ou non, date de création ; on y ajoute l'**offre
  actuelle** (puce « Cabinet — IA Essentiel », « Essai jusqu'au 12/03 », « Sans abonnement »).

---

## 2. Vue d'ensemble (`/compte`)

But : en un regard, savoir si tout va bien et quoi faire.

### 2.1 Contenu

1. **Bandeau d'actions** (n'apparaît que s'il y a quelque chose à faire, par ordre de gravité) :
   - Paiement à valider (3-D Secure) → bouton « Valider le paiement » (lien de l'e-mail `BILLING_PAYMENT_ACTION_REQUIRED`,
     sinon le portail) ;
   - Échéance impayée (`PAST_DUE`) : « Votre accès est maintenu jusqu'au {grace_until}. » → « Mettre à jour ma carte » ;
   - Confirmation de sauvegarde en attente → `/compte/sauvegardes` ;
   - Identité de facturation manquante (bloque tout achat) → `/compte/profil` ;
   - Adresse e-mail non confirmée ;
   - Crédits IA épuisés ou < 10 % → `/compte/assistant-ia#credits`.
2. **Quatre tuiles** (`ea-stat`) :
   - **Offre** : nom, statut, prochaine échéance ou fin d'essai, montant TTC ;
   - **Assistant IA** : jauge crédits inclus + crédits achetés, « 12,40 € restants jusqu'au 31/01 » ;
   - **Sauvegarde** : volume utilisé / quota (`/account/backup`), dernière synchronisation ;
   - **Appareils** : nombre d'appareils reliés, dernier utilisé.
3. **Derniers documents** : les 3 dernières factures (téléchargement direct).
4. **Raccourcis** : « Configurer l'assistant dans Obsidian », « Télécharger mes factures de l'année ».

### 2.2 API

`GET /account`, `GET /account/billing/subscriptions`, `GET /account/billing/entitlements`,
`GET /account/llm/usage` (période en cours) + `GET /account/llm/wallet`, `GET /account/backup`,
`GET /account/devices`, `GET /account/billing/invoices`. Appels **en parallèle** ; chaque tuile a son propre état de
chargement et d'erreur (une tuile en erreur n'empêche pas les autres).

---

## 3. Abonnement (`/compte/abonnement`)

### 3.1 Sans abonnement

Présentation compacte des **deux offres** de la famille BASE (`GET /account/billing/products`, champ `eligible`
et raison) avec le bouton « Essayer 30 jours » ou « Souscrire », plus un lien vers la page complète `/tarifs`.

### 3.2 Avec abonnement

| Bloc | Contenu | API |
|---|---|---|
| Offre actuelle | nom, ce qu'elle comprend (OCR, MCP, sauvegarde 10 Go, IA 20 €/mois), statut (`ea-status-badge`) | `GET /account/billing/subscriptions` |
| Période | début, fin, prochain prélèvement (montant TTC), ou « Essai gratuit jusqu'au … — aucun prélèvement avant » + compte à rebours | idem |
| Changement prévu | « Passage à l'offre sans IA le 01/02 » + « Annuler ce changement » | `DELETE /account/billing/subscriptions/{id}/pending-change` |
| Changer d'offre | comparaison côte à côte des 2 niveaux, différence de prix, effet **avant** confirmation (§3.3) | `POST …/{id}/change` |
| Moyen de paiement et résiliation | « Gérer ma carte et ma résiliation » → portail du prestataire (nouvel onglet) | `POST /account/billing/portal` |
| Droits | ce que le compte a et pourquoi (abonnement, accès offert par alex-app.fr, ancien client), avec échéance | `GET /account/billing/entitlements` |
| Historique | événements de l'abonnement (début d'essai, conversion, changements, échéances) dérivés des factures et dates | — |

### 3.3 Changer de niveau — règles d'affichage

- **Montée** (sans IA → avec IA) : « Immédiat. Vous payez aujourd'hui la différence au prorata jusqu'au {fin de
  période} (environ {estimation} TTC), puis 58,80 € TTC par mois. L'assistant IA est activé dès la confirmation du
  paiement. » L'estimation est indicative (le montant exact est calculé par le prestataire) ; après validation,
  l'écran attend la confirmation (polling de l'abonnement, 30 s) et affiche « Paiement en cours de confirmation »
  au-delà.
- **Descente** (avec IA → sans IA) : « À la fin de la période payée, le {date}. Vous gardez l'IA jusque-là. Vos
  crédits achetés restent sur votre compte jusqu'à leur expiration et redeviennent utilisables si vous reprenez
  l'offre IA ; d'ici là, l'assistant fonctionne avec votre propre clé. » Bouton « Programmer le changement ».
- **Pendant l'essai** : « Immédiat, sans frais : votre essai continue jusqu'au {date}. »
- Bouton de confirmation libellé avec l'effet (« Passer à l'offre IA maintenant »), jamais « OK ».

### 3.4 Souscrire (parcours)

1. Choix de l'offre (ici ou sur `/tarifs`) → si le profil de facturation manque : formulaire **dans le flux**
   (même composant que `/compte/profil`), puis retour automatique au choix.
2. Récapitulatif : offre, prix HT/TTC, essai 30 jours, « Carte demandée, aucun prélèvement avant le {date} »,
   rappel des CGV (case à cocher), mention « Un essai par cabinet (SIREN) ».
3. `POST /account/billing/checkout {priceId, trial}` → redirection vers `checkoutUrl` (page du prestataire).
4. Retour sur `/compte/abonnement?abonnement={id}` : « Nous attendons la confirmation de votre banque… » (polling de
   `GET /account/billing/subscriptions` jusqu'à `TRIALING`/`ACTIVE`, 60 s), puis écran de bienvenue avec les étapes
   suivantes : relier Obsidian (`/installation`), configurer l'assistant (`/compte/assistant-ia#copilot`).
5. Retour avec `annule=1` : « Paiement interrompu, rien n'a été prélevé. » + « Reprendre ».

**Jamais** d'activation sur la foi du retour navigateur : l'interface attend l'état serveur (règle du backend).

---

## 4. Assistant IA (`/compte/assistant-ia`)

Sous-sections avec ancres : `#consommation`, `#credits`, `#cles`, `#copilot`, `#alertes`.

### 4.1 Sans offre IA (rôle `LLM_ROUTER` absent)

- Explication courte : « Vous utilisez l'assistant avec **votre propre clé** (Anthropic, OpenAI…) : alex-app.fr ne
  facture rien et ne voit rien. » + lien `/ressources/apportez-votre-ia`.
- Encadré offre IA : « 20 € de crédits IA par mois, modèles hébergés en Europe ou ailleurs (zone affichée), sans
  compte chez un fournisseur » → bouton vers le changement de niveau.
- Si l'accès vient de se terminer (`LLM_ACCESS_ENDED`) : « Vos clés sont conservées mais refusées ; vos crédits
  achetés restent valables jusqu'au {date}. »

### 4.2 Consommation (`#consommation`)

- **Jauge principale** (`ea-gauge`) : crédits inclus de la période (utilisés / restants / réservés en cours) +
  segment portefeuille (crédits achetés disponibles). Phrase de synthèse :
  « 12,40 € restants : 7,60 € inclus jusqu'au 31/01 puis 4,80 € de crédits achetés. »
- Période : dates (mensuelle ; essai = une seule période jusqu'à la fin de l'essai), seuils d'alerte de l'offre.
- **Graphique** : dépense par jour de la période (barres), par modèle (barres empilées).
- **Par clé** : tableau clé (nom, préfixe, type personnelle/appareil) → requêtes, dépense, budget propre de la clé.
- **Par modèle** : modèle (nom affiché, prestataire, zone « Mistral AI · Europe »), requêtes, dépense.
- **Historique** : 12 dernières périodes (tableau + barres), export CSV (`GET /account/llm/usage.csv?from&to`).
- **Journal des requêtes** (`GET /account/llm/requests?from&to&before&limit`) : date, modèle, zone, flux ou non,
  statut, tokens (entrée / cache / sortie / raisonnement), montant, durée. Pagination par curseur (« Charger plus »).
  Mention fixe : « Aucun contenu de vos échanges n'est conservé : seules ces métadonnées le sont, 3 mois. »
- API : `GET /account/llm/usage`, `GET /account/llm/requests`, `GET /account/llm/usage.csv`.

### 4.3 Crédits (`#credits`)

- Solde disponible, réservé (requêtes en cours), prochaine expiration (« 30 € expirent le 12/11 »).
- **Lots** : origine (achat, offert, compensation), crédits, restant, expiration, gelé (litige) — avec explication du
  gel.
- **Mouvements** (grand livre, paginé par curseur) : date, type (achat, consommation, expiration, remboursement,
  ajustement), montant signé, lot.
- Règle de consommation affichée : « Les crédits inclus sont utilisés d'abord, puis vos crédits achetés, les plus
  proches de leur expiration en premier. »
- **Acheter des crédits** : cartes des recharges éligibles (`GET /account/billing/products`, famille
  `LLM_CREDITS`), même parcours que §3.4 (commande ponctuelle, retour sur `/compte/achats?commande=`).
- Solde négatif (remboursement forcé) : bandeau « Votre solde de crédits est négatif : la consommation sur crédits
  achetés est suspendue. Contactez-nous. »
- API : `GET /account/llm/wallet?cursor`, `POST /account/billing/checkout`.

### 4.4 Clés API (`#cles`) — et le besoin « recopier la clé dans Copilot »

**Contrainte de sécurité (décision du backend)** : une clé `alx_…` n'est stockée que sous forme d'empreinte SHA-256 ;
elle est **affichée une seule fois** à sa création et **ne peut pas être réaffichée**. L'interface doit rendre ce
fonctionnement naturel plutôt que frustrant :

- Liste (`GET /account/llm/keys`) : nom, préfixe `alx_ab12…`, type (personnelle / appareil « Obsidian — MacBook »),
  créée le, dernier usage, expire le, budget mensuel propre, modèles autorisés, statut.
- **« Créer une clé »** (`POST /account/llm/keys {name, expiresInDays: 30|90|365, monthlyBudgetMicroEur?,
  allowedRoutes?}`) → **`ea-secret-once`** :
  - la clé en clair dans un champ en police mono, bouton **Copier** (et « Copier la configuration Copilot », §4.5) ;
  - avertissement : « Cette clé ne sera plus jamais affichée. Copiez-la maintenant dans Copilot ou votre
    gestionnaire de mots de passe. » ;
  - le bouton « J'ai copié la clé » n'est actif qu'après une copie (ou un clic explicite « Je l'ai notée
    autrement ») ; fermer sans copier demande confirmation ;
  - la clé n'est jamais mise dans l'URL, le stockage local, les journaux ou un message d'erreur ; elle est effacée de
    la mémoire du composant à la fermeture.
- **« Je ne retrouve plus ma clé »** (action sur chaque clé personnelle) = **régénérer** : crée une nouvelle clé aux
  mêmes réglages (nom, budget, modèles, durée), l'affiche une fois, puis propose de **révoquer l'ancienne** (cochée
  par défaut ; décocher la garde le temps de mettre à jour un autre poste). Explication : « Pour votre sécurité, nous
  ne conservons pas votre clé : nous en créons une nouvelle. »
- **Clés d'appareil** : gérées automatiquement par l'application de bureau (rotation tous les 90 jours) ; l'avocat
  n'a en principe rien à recopier. Seule action : révoquer (« Cet appareil devra se reconnecter »).
- Modifier : nom, budget mensuel propre, modèles autorisés (`PATCH /account/llm/keys/{id}`).
- Révoquer (`DELETE /account/llm/keys/{id}`) avec confirmation (« Copilot cessera de répondre avec cette clé »).
- Limite : 10 clés actives (`llm.keys.max-active-per-account`) ; au-delà, message et invitation à révoquer.
- Sécurité : chaque création envoie l'e-mail `LLM_KEY_CREATED` (rappel affiché).

> Option écartée : réafficher une clé existante. Elle imposerait de stocker la clé chiffrée de façon réversible
> côté serveur ; une fuite de la base ou de la clé maîtresse exposerait alors toutes les clés. La régénération donne
> le même résultat pour l'utilisateur (une clé à coller) sans ce risque.

### 4.5 Configurer Copilot (`#copilot`)

Le plugin alex-app ne peut pas écrire la clé dans Copilot (Copilot réécrit son propre `data.json`) : l'avocat la
colle lui-même, une fois.

- Encadré pas-à-pas illustré (captures de Copilot) :
  1. Obsidian → Réglages → Copilot → **Model** → « Add Custom Model » ;
  2. **Provider** : « OpenAI Format » (3rd party) ;
  3. **Base URL** : `https://api.alex-app.fr/llm/v1` — `ea-copy-field` ;
  4. **Model name** : le modèle conseillé (route par défaut du compte, ex. `qwen4-max`) — `ea-copy-field`, avec la
     liste des autres modèles disponibles (nom, prestataire, zone, prix client par million de tokens) ;
  5. **API key** : votre clé `alx_…` (bouton « Créer une clé pour Copilot » si aucune clé personnelle n'est active, ou
     « Régénérer » sinon) ;
  6. « Verify » puis choisir le modèle comme modèle par défaut.
- Bouton **« Copier la configuration »** : copie un bloc texte (URL, modèle, clé si elle vient d'être créée).
- Recommandation affichée : « Activez le streaming : les modèles de raisonnement peuvent réfléchir plusieurs minutes
  avant de répondre. »
- **Tester ma configuration** : champ « collez votre clé » → l'interface appelle `GET /llm/v1/models` avec cette clé
  (Bearer, depuis le navigateur, same-origin) et affiche « Clé valide · 3 modèles disponibles · 12,40 € restants »
  (`GET /llm/v1/usage`) ; la clé n'est ni stockée ni envoyée ailleurs.
- API : `GET /account/llm/config` (besoin B9 du socle) ; à défaut, `GET /account/llm/keys` + valeurs connues.

### 4.6 Alertes (`#alertes`)

- Seuils de l'offre (ex. 80 %, 100 %) ; interrupteur « Ne pas m'alerter avant 100 % » (`PUT /account/llm/alerts
  {optOut}`) ; rappel : « L'alerte à 100 % et les e-mails de sécurité sont toujours envoyés. »

---

## 5. Factures (`/compte/factures`)

### 5.1 Liste

| Colonne | Détail |
|---|---|
| Numéro | `F2027-000123`, `AV2027-000004` (avoir : badge « Avoir », lien vers la facture corrigée) |
| Date | date d'émission |
| Objet | « Cabinet — IA Essentiel · janvier 2027 », « Crédits IA — recharge 50 € » (lignes du document) |
| Période | pour un abonnement |
| HT · TVA · TTC | `ea-money` |
| Statut | « Payée le 03/01 » (toujours acquittées) |
| Action | **Télécharger le PDF** (`GET /account/billing/invoices/{id}.pdf`) |

- Filtres : année, type (facture / avoir) ; recherche par numéro.
- **Totaux de l'année** en tête (HT, TVA, TTC) : utiles pour la comptabilité du cabinet.
- **Télécharger tout** : les PDF de l'année filtrée (téléchargements successifs côté navigateur, ou archive quand
  B7 existera côté client).
- Mention : « Factures électroniques au format Factur-X (PDF/A-3 avec données structurées), émises par {vendeur}.
  Conservez-les : elles restent disponibles ici tant que votre compte existe. »
- Lien « Mes informations de facturation » → `/compte/profil` (« Les factures déjà émises ne changent pas. »).
- Vide : « Aucune facture pour l'instant : la première arrive à la fin de votre essai. »
- API : `GET /account/billing/invoices`, `GET /account/billing/invoices/{id}.pdf` (le navigateur télécharge ;
  `Content-Disposition` fournit le nom de fichier).

### 5.2 Achats ponctuels (`/compte/achats`)

Liste des commandes (`GET /account/billing/orders`) : produit, date, montant, statut (« En attente de paiement »,
« Payée », « Remboursée partiellement »…), facture liée. Page de retour de paiement (`?commande={id}`) avec polling
(`GET /account/billing/orders/{id}`), y compris le cas SEPA (« Le prélèvement prend quelques jours ; vos crédits
seront ajoutés à sa confirmation »).

---

## 6. Appareils (`/compte/appareils`) — existant, à compléter

Existant : liste et retrait (`GET/DELETE /account/devices`). Compléments : par appareil, services autorisés (OCR,
MCP, sauvegarde, IA), date de la dernière utilisation, expiration de l'autorisation (90 jours), clé IA d'appareil
liée ; texte « Un appareil perdu ou volé ? Retirez-le : il perd immédiatement l'accès, y compris aux sauvegardes. »

## 7. Sauvegardes (`/compte/sauvegardes`) — existant, à compléter

Existant : `ea-backup-panel`. Compléments : quota de l'offre (10 Go) et ce qu'il devient à la fin de l'abonnement
(« conservées 30 jours, puis effacées » ; date d'effacement prévue si `backup_retention` existe, lien « Me
réabonner »).

## 8. Profil (`/compte/profil`) — existant (ex-onglet Facturation)

Identité de facturation (raison sociale, adresse, SIREN, SIRET, TVA). Ajouts : explication « exigé avant tout achat
(vente entre professionnels) », « un essai par SIREN », et l'effet d'une modification (« s'applique aux prochaines
factures »). Paramètre `?retour=` pour revenir au parcours d'achat.

## 9. Sécurité (`/compte/securite`)

| Bloc | Contenu | API |
|---|---|---|
| Mot de passe | ancien, nouveau, confirmation ; règles (longueur) ; effet « vos autres sessions et appareils sont déconnectés » | `PUT /account/password` |
| Sessions | (B8) liste des sessions du site, « Se déconnecter partout » | `GET/DELETE /account/sessions` |
| Supprimer mon compte | conséquences listées (abonnements résiliés, sauvegardes effacées immédiatement, factures conservées 10 ans au nom de l'acheteur, crédits perdus) ; mot de passe ; e-mail de confirmation | `POST /account/deletion` |

**`/compte/supprimer?token=…`** (lien d'e-mail) : page de confirmation, **POST uniquement au clic** (comme
`/compte/confirmer`), rappel des conséquences, puis écran final « Compte supprimé ».

---

## 10. Page de vente (`/tarifs`, publique)

- Données : `GET /billing/catalog` (public, sans session, aucune donnée interne). Pré-rendue avec une copie des offres
  au build **et** rafraîchie au chargement (prix à jour).
- Deux cartes (famille BASE) côte à côte, l'offre IA mise en avant ; bascule « Essai gratuit de 30 jours » ; prix
  **HT** en grand (clientèle professionnelle) et TTC en dessous ; ce que comprend chaque offre (OCR, MCP, sauvegarde
  10 Go, 20 € de crédits IA/mois) ; recharge de crédits en dessous (réservée à l'offre IA).
- FAQ : essai et carte, résiliation, où vont mes données, zones des modèles, conservation des sauvegardes après
  résiliation, factures Factur-X.
- Boutons : non connecté → inscription puis retour au choix ; connecté → parcours §3.4.
- Tant que les paiements sont désactivés en production (`503 BILLING_DISABLED`) : bouton « Être prévenu de
  l'ouverture » (inscription) au lieu de « Souscrire ».

---

## 11. Couverture de l'API client

| API | Écran |
|---|---|
| `GET /account`, `PUT /account/billing` | en-tête, Profil |
| `PUT /account/password`, `POST /account/deletion`, `POST /account/deletion/confirm` | Sécurité, `/compte/supprimer` |
| `GET/DELETE /account/devices` | Appareils |
| `GET /account/backup`, confirmations, quarantaine | Sauvegardes |
| `GET /billing/catalog` | `/tarifs` |
| `GET /account/billing/products`, `POST …/checkout` | Abonnement, Crédits, `/tarifs` |
| `GET /account/billing/orders`, `…/{id}` | Achats, retours de paiement |
| `GET /account/billing/subscriptions`, `POST …/{id}/change`, `DELETE …/{id}/pending-change`, `POST /account/billing/portal` | Abonnement |
| `GET /account/billing/invoices`, `…/{id}.pdf` | Factures |
| `GET /account/billing/entitlements` | Abonnement (Droits), Vue d'ensemble |
| `GET /account/llm/usage`, `…/requests`, `…/usage.csv` | Assistant IA — Consommation |
| `GET /account/llm/wallet` | Assistant IA — Crédits |
| `GET/POST /account/llm/keys`, `PATCH/DELETE …/{id}` | Assistant IA — Clés |
| `PUT /account/llm/alerts` | Assistant IA — Alertes |
| `GET /llm/v1/models`, `GET /llm/v1/usage` (clé de l'utilisateur) | Assistant IA — Tester ma configuration |

Hors interface web (appareil seulement) : `/desktop/v1/*`, `/desktop/llm/v1/*`, `/backup/v1/*`, `/oauth/*` (sauf
`/autoriser`), `/llm/v1/chat/completions`.
