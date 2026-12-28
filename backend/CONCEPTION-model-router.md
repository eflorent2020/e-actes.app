# CONCEPTION — Model router (API compatible OpenAI)

Statut : **proposition v3** (à valider avant implémentation) · Périmètre : `backend/` (Java) + configuration du
reverse proxy (`deploy/caddy/`, `frontend/Caddyfile`, `DEPLOY.md`) · Date : 2026-12-28

L'API Java devient un **routeur de modèles** : elle expose aux clients une API **compatible OpenAI**
(`/models`, `/chat/completions`), authentifiée par **clé API** (`Authorization: Bearer …`), et relaie chaque
requête vers une **route** (un modèle chez un fournisseur) configurée en base : URL, clé, modèle, niveau de
raisonnement préconisé, prix d'achat et **coefficient de marge**. Elle **compte** chaque requête en **crédits
(euros)**, la **plafonne** selon l'offre du compte et **alerte par e-mail** à l'approche du plafond.

Le plugin Obsidian (story séparée) sera un simple client OpenAI configuré sur cette API.

---

## 1. Décisions actées

| Sujet | Décision |
|---|---|
| Protocole exposé | API **compatible OpenAI** (Chat Completions). Documentée dans `static/openapi.yaml` (Swagger). |
| Authentification client | **Clés API** générées par l'utilisateur, stockées **hachées** côté serveur, envoyées en `Authorization: Bearer alx_…`. |
| Nom du modèle | Le client **voit le vrai nom** du modèle chez le fournisseur (`/models`, et `model` des réponses relayé tel quel). L'`id` d'une route reste un identifiant stable choisi par l'admin. |
| Raisonnement | Le client **peut choisir** `reasoning_effort` parmi les valeurs autorisées de la route ; à défaut, la valeur **préconisée** s'applique. |
| Unité de plafond | **Crédits en euros** (micro-euros, `bigint`). Crédit débité = prix d'achat × change × **coefficient de marge**. |
| Marge | **×1,30 par défaut**, inscrit **en base sur chaque route** (`llm_model.margin_bp`, défaut de colonne `13000`), modifiable route par route ; coefficient d'**offre** optionnel. Coût d'achat et montant facturé stockés séparément. |
| Zone géographique | Renseignée sur chaque fournisseur ; **« UE seulement » imposable** par offre ou par compte. |
| RAG | Les appels d'outils (mcp.alex-app.fr) ne passent pas par le routeur et ne sont pas comptés. Tout ce que le fournisseur facture (prompt et contexte RAG inclus) est compté. |
| Contenus | **Aucun prompt ni aucune réponse stockés ou journalisés.** Métadonnées seulement. |
| Alertes | **E-mails de consommation dès la V1** (seuils de l'offre, 80 % et 100 % par défaut) + alerte admins. |
| Fournisseurs V1 | Fournisseurs **compatibles OpenAI** uniquement (OpenAI, Mistral, Scaleway, OVH AI Endpoints…). Champ `dialect` prévu pour d'autres. |
| Streams longs | Chaîne de délais cohérente (§11), keep-alive SSE, reverse proxy sans buffering ni compression sur `/llm/*`. |
| Modèle par défaut et bascule | Les routes ont un **rang de priorité** ; la route de rang 1 (accessible au compte) est le **modèle par défaut** (`model: "auto"` ou absent). En cas de défaut d'un fournisseur, **bascule automatique à la route suivante** dans l'ordre de priorité (§5.5). |
| Bascule vers une route plus chère | **Acceptée telle quelle** : le client paie la route servie (signalée par `x-alex-route`). |
| Intégration Obsidian | Le plugin **fournit lui-même** une clé d'appareil (via sa session DPoP), liée à l'appareil, jamais affichée ; clé personnelle créée sur le site **affichée une seule fois** pour les autres clients (§19). |
| Crédits et paiement | **Abonnement + recharges dès la V1**. Conception indépendante du prestataire de paiement (Stripe ou autre), prête pour lui : crédits inclus renouvelés par période, crédits achetés en lots **valables 12 mois**, grand livre, achats à cycle de vie, événements de paiement idempotents, remboursements, litiges (§20). Souscription réservée aux rôles **`CUSTOMER` et `FREEBIE`** ; elle donne `LLM_ROUTER`. Recharges réservées aux comptes `LLM_ROUTER`. |
| Factures | **alex-app.fr émet ses propres factures** et avoirs (numérotation continue, Factur-X), le prestataire ne fait qu'encaisser (§20.12). |
| Clés des fournisseurs | **Plusieurs clés par fournisseur** (2 ou 3, une principale et des secours) partagées par l'ensemble des clients (ordre de grandeur : une centaine) ; bascule de clé avant bascule de route (§5.6). |
| Information du client | Le client voit le **nom du prestataire et la zone** (« Mistral AI · Europe »), le modèle et **son** prix en crédits ; **jamais** ce que le fournisseur facture à alex-app.fr (prix d'achat, marge, clé utilisée, identifiants internes). |
| Accès au routeur | **Rôle dédié `LLM_ROUTER`**, porté par un **droit d'accès** : l'abonnement IA (ou un accès accordé par l'admin). Sans ce rôle, le client utilise **sa propre clé** chez un fournisseur (BYOK) et le routeur reste **inactif** pour lui. `CUSTOMER` / `FREEBIE` ne donnent pas accès au routeur ; ils permettent de souscrire (§9.5). |
| Paramètres métier | **En base, modifiables par l'API admin** (rôle `ADMIN`), jamais en dur ni dans la configuration de l'application : identité de facturation d'alex-app.fr, prix (recharges, abonnements, routes, marges), plateforme de facturation électronique, limites (offres, comptes, clés des fournisseurs, réglages d'exploitation). Chaque modification est tracée (§20.14). |
| Administration | API d'admin complète (§5.4), **endpoints de test** inclus : connexion fournisseur, appel réel d'une route, simulation du routage, test de toutes les routes, e-mail d'alerte de test. |

## 2. Hors périmètre (V1)

- API Responses, embeddings, images, audio, `/completions` legacy.
- Adaptateurs non-OpenAI (Anthropic Messages, Gemini) — le modèle de données les prévoit.
- Écrans du site (clés, consommation, préférences d'alerte) : story frontend séparée ; l'API les rend possibles.
- Le **branchement de Stripe** est une story à part (lot 7, livrée avec la V1) : la conception (§20) prévoit tout ce
  dont il a besoin ; un prestataire factice permet de tester le circuit complet sans lui.
- La transmission des factures à une plateforme agréée (facturation électronique) : port prévu (§20.12), à
  brancher avant le 1er septembre 2027.
- La recharge automatique (prélèvement sans action du client) : modèle de données prévu, pas en V1.
- Tarifs par paliers de contexte (ex. prix différent au-delà de 200 k tokens) : colonne prévue plus tard.
- Accès par jeton OAuth (ressource `https://api.alex-app.fr/llm`) : possible plus tard, le préfixe `alx_` des
  clés permet de distinguer les deux.

---

## 3. Vue d'ensemble

```
 Client OpenAI (plugin Obsidian, Continue, curl…)
   │  Authorization: Bearer alx_…
   ▼
 Edge Caddy (pas de buffering, pas de compression, délais longs sur /llm/*)
   ▼
 alex-api  /api/llm/v1/…
   ├─ 1. LlmKeyFilter        clé → user_id, rôles (SHA-256, cache court)
   ├─ 2. Policy              route autorisée ? zone UE ? raisonnement autorisé ? débit ? streams ?
   ├─ 3. Reservation (tx 1)  réserve le montant maximal estimé (avec marge) sur la période
   ├─ 4. Upstream call       HttpClient → fournisseur (aucune connexion DB tenue)
   │       └ SSE relayé tel quel, keep-alive pendant les silences, `usage` lu au passage
   └─ 5. Settlement (tx 2)   coût d'achat + montant facturé, journal, seuils d'alerte → Outbox
```

Base URL côté client : **`https://api.alex-app.fr/llm/v1`** (hôte public de l'API ; `www.alex-app.fr/api/llm/v1`
fonctionne aussi, même backend). Le préfixe `/llm` évite toute collision avec `/backup/v1`.

---

## 4. API exposée aux clients

### 4.1 Authentification

`Authorization: Bearer alx_<43 caractères base64url>` sur toutes les routes `/llm/v1/**`.
Pas de cookie, pas de CSRF sur cette chaîne (chaîne Spring Security dédiée, `securityMatcher("/llm/v1/**")`).
Erreur : `401` au format OpenAI (`invalid_api_key`).

### 4.2 `GET /llm/v1/models` — découverte

Format OpenAI standard, filtré : seules les routes **actives**, **autorisées à l'offre** du compte et
**conformes à sa contrainte de zone** apparaissent. Champs d'extension préfixés `alex_` (ignorés par les clients
standards). Les prix affichés sont ceux **payés par le client** (marge incluse), jamais le prix d'achat :

```json
{
  "object": "list",
  "data": [{
    "id": "mistral-large-eu",
    "object": "model",
    "created": 1767225600,
    "owned_by": "mistral",
    "alex_default": true,
    "alex_priority": 1,
    "alex_display_name": "Mistral Large (UE)",
    "alex_description": "Rédaction et analyse courantes",
    "alex_upstream_model": "mistral-large-2511",
    "alex_provider": "Mistral AI",
    "alex_region": "EU",
    "alex_region_label": "Europe",
    "alex_reasoning": { "recommended": "medium", "allowed": ["none", "low", "medium", "high"] },
    "alex_context_window": 128000,
    "alex_max_output_tokens": 8192,
    "alex_price_eur_per_mtok": { "input": 2.60, "cached_input": 0.65, "output": 7.80 }
  }]
}
```

**Ce que le client voit, et rien d'autre** : nom du prestataire, zone, modèle, raisonnement, limites, **son** prix
en crédits. Jamais : prix d'achat, marge, taux de change, clé du fournisseur utilisée, identifiants internes de
route ou de requête chez le fournisseur, motifs techniques d'une bascule. La politique de conservation des données
de chaque prestataire figure dans la liste publique des sous-traitants (CGU), pas dans l'API.

La liste est triée par **priorité** ; `alex_default: true` marque la première route accessible au compte (celle
qu'utilise `model: "auto"`).

`GET /llm/v1/models/{id}` : un seul objet, `404 model_not_found` sinon.

L'`id` est celui de la route (unique) : un même modèle peut être servi par deux fournisseurs (Mistral direct et
Scaleway, par exemple) à des prix et dans des zones différents ; le vrai nom est dans `alex_upstream_model`.

### 4.3 `POST /llm/v1/chat/completions`

Contrat Chat Completions. Le corps est traité par **liste blanche** :

| Paramètre client | Traitement |
|---|---|
| `model` | `id` d'une route, ou **`"auto"` / absent → modèle par défaut** (§5.5). Inconnu, inactif ou non autorisé → `404 model_not_found` / `403 model_not_allowed`. Remplacé par `upstream_model` vers le fournisseur. |
| `messages`, `tools`, `tool_choice`, `response_format`, `temperature`, `top_p`, `stop`, `seed`, `parallel_tool_calls` | Transmis. |
| `max_tokens` / `max_completion_tokens` | **Plafonné** à `max_output_tokens` de la route ; absent → valeur de la route. |
| `reasoning_effort` | **Libre parmi `allowed_reasoning_efforts`** de la route ; absent → `recommended_reasoning_effort` ; valeur non autorisée → `400 invalid_reasoning_effort` (message listant les valeurs permises). Route sans raisonnement → paramètre non transmis. |
| `stream` | Transmis. |
| `stream_options` | **Forcé** à `{"include_usage": true}` (comptage fiable). Le chunk final `usage` est relayé au client. |
| `n` > 1 | Refusé `400` (multiplie le coût). |
| `user` | Remplacé par un pseudonyme stable (`HMAC(user_id)`) : le fournisseur ne voit jamais l'e-mail. |
| autres champs | Supprimés. |

Les paramètres imposés par la route (`extra_params`, §5.2) sont fusionnés **en dernier**.

En-tête de requête facultatif : `x-alex-failover: off` — le client refuse la bascule (il veut **cette** route
ou une erreur), utile puisqu'il voit le vrai nom du modèle.

Réponse : celle du fournisseur, relayée **sans réécriture** (le champ `model` est le vrai nom renvoyé par le
fournisseur). En-têtes ajoutés :

| En-tête | Contenu |
|---|---|
| `x-request-id` | Identifiant de la ligne `llm_usage`. |
| `x-alex-route` | `id` de la route effectivement servie. |
| `x-alex-failover-from` | Présent après une bascule : `id` de la route demandée (ou `auto`). |
| `x-alex-attempts` | Nombre de routes essayées (1 sans bascule). |
| `x-alex-reasoning-effort` | Valeur appliquée (préconisée ou choisie). |
| `x-alex-credits-remaining` | Micro-euros restants (après régularisation en non-streaming ; avant appel en streaming, la valeur exacte arrive via `/usage`). |

### 4.4 `GET /llm/v1/usage` — extension Alex

```json
{
  "period": { "start": "2027-01-01T00:00:00+01:00", "end": "2027-02-01T00:00:00+01:00" },
  "allowance": { "budget_micro_eur": 10000000, "spent_micro_eur": 2350000, "reserved_micro_eur": 40000 },
  "wallet": { "available_micro_eur": 15000000, "reserved_micro_eur": 0, "next_expiry": "2027-11-30" },
  "remaining_micro_eur": 22610000,
  "topup_url": "https://www.alex-app.fr/compte/credits",
  "alert_thresholds_percent": [80, 100],
  "limits": { "requests_per_minute": 20, "concurrent_streams": 2, "eu_only": true },
  "tokens": { "input": 812345, "cached_input": 120000, "output": 98765, "reasoning": 31000 },
  "by_model": [{ "model": "mistral-large-eu", "requests": 412, "spent_micro_eur": 2100000 }]
}
```

Le client ne voit que des montants **facturés** (marge incluse). `allowance` = crédits inclus dans l'offre pour
la période, `wallet` = crédits achetés ou offerts (§20) ; `remaining` = somme des deux.

### 4.5 Erreurs (format OpenAI, pas RFC 9457 sur ces routes)

```json
{ "error": { "message": "…", "type": "…", "param": null, "code": "…" } }
```

| HTTP | `code` | Cas |
|---|---|---|
| 400 | `invalid_request_error` | Corps invalide, `n>1`, corps > limite. |
| 400 | `invalid_reasoning_effort` | Valeur hors `allowed_reasoning_efforts`. |
| 401 | `invalid_api_key` | Clé absente, inconnue, révoquée, expirée. |
| 403 | `llm_access_required` | Compte sans rôle `LLM_ROUTER` (pas d'abonnement IA ni d'accès accordé : mode BYOK). |
| 403 | `model_not_allowed` / `region_not_allowed` | Offre ou contrainte UE. |
| 404 | `model_not_found` | Route inconnue ou inactive. |
| 429 | `rate_limit_exceeded` | Débit ou streams simultanés (`Retry-After`). |
| 429 | `insufficient_quota` | Crédits épuisés : crédits inclus de la période **et** portefeuille (code utilisé par OpenAI : les clients savent l'afficher). |
| 502 / 504 | `upstream_error` / `upstream_timeout` | Toutes les routes essayées ont échoué (le message indique le nombre de tentatives, jamais les détails internes). |
| 503 | `no_route_available` | Aucune route utilisable : toutes désactivées, hors zone, hors offre ou en quarantaine (§5.5). |

En streaming, une erreur survenant **après** l'envoi des en-têtes est émise comme dernier événement SSE
`data: {"error": {…}}` puis le flux est fermé (comportement des API OpenAI-compatibles).

`ApiExceptionHandler` reste RFC 9457 ailleurs ; un `@RestControllerAdvice` limité au paquet `llm` produit ce
format.

---

## 5. Configuration des fournisseurs et des routes (base de données)

Deux notions séparées : le **fournisseur** (où, chez qui, avec quelle clé) et la **route** (`llm_model` : quel
modèle, à quel prix d'achat, avec quelle marge et quels réglages).

### 5.1 `llm_provider`

| Colonne | Rôle |
|---|---|
| `id` uuid, `code` text unique | Identifiant (`mistral`, `scaleway-par`, `openai-us`…). |
| `display_name` | « Mistral AI ». |
| `legal_entity`, `country` | Prestataire et pays du siège (information RGPD, registre des sous-traitants). |
| `region` | Zone d'**inférence** : `FR`, `EU`, `US`, `OTHER`. `FR` ⊂ `EU` pour le filtre UE. |
| `data_retention` | Texte court : « ZDR », « 30 jours, sans entraînement »… (admin et liste publique des sous-traitants ; pas dans l'API client). |
| `dialect` | `OPENAI` seulement en V1. |
| `base_url` | `https://…/v1` — **https obligatoire**, hôte résolu non privé (anti-SSRF). |
| `key_strategy` | `PRIORITY` (principale, puis secours ; défaut) ou `ROUND_ROBIN` (répartition de charge entre les clés actives). Les clés sont dans `llm_provider_key` (§5.6). |
| `price_currency` | Devise des tarifs du fournisseur : `EUR`, `USD`. |
| `timeout_headers`, `timeout_first_byte`, `timeout_idle` | Interval, valeurs par défaut 20 s / 300 s / 120 s (§5.5, §11). |
| `enabled`, `created_at`, `updated_at` | |

### 5.2 `llm_model` (une route)

| Colonne | Rôle |
|---|---|
| `id` uuid, `route_id` text unique | Identifiant public (`mistral-large-eu`), `^[a-z0-9][a-z0-9.-]{1,63}$`. |
| `display_name`, `description` | Affichage. |
| `provider_id` | FK `llm_provider`. |
| `upstream_model` | Nom réel chez le fournisseur (`mistral-large-2511`…), **visible du client**. |
| `recommended_reasoning_effort` | Valeur préconisée (appliquée à défaut). |
| `allowed_reasoning_efforts` text[] | Valeurs que le client peut choisir (vide = route sans raisonnement). |
| `max_output_tokens`, `context_window` | Plafonds. |
| `extra_params` jsonb | Paramètres imposés, fusionnés en dernier (ex. `{"safe_prompt": true}`). |
| `cost_input`, `cost_cached_input`, `cost_output` | **Prix d'achat**, en micro-unités de `price_currency` par million de tokens. |
| `margin_bp` | Coefficient de marge de la route, en points de base, **obligatoire**, `13000` (×1,30) par défaut à la création. |
| `min_charge_micro_eur` | Montant minimal facturé par requête réussie (0 par défaut). |
| `allowed_plans` text[] | Codes des offres qui y ont accès (vide = toutes les offres). L'accès au routeur lui-même est le rôle `LLM_ROUTER` (§9.5). |
| `priority` | **Rang de priorité** (1 = premier), unique. Ordonne `/models`, désigne le modèle par défaut, fixe l'ordre de bascule. |
| `failover_target` | La route peut-elle **recevoir** une bascule venue d'une autre route (défaut `true`). `false` pour une route chère ou spécialisée qu'on ne veut servir que sur demande explicite. |
| `enabled`, `created_at`, `updated_at` | |

Un changement de prix, de marge ou de change ne réécrit pas l'historique : tout est **figé** dans `llm_usage` au
moment de la requête.

### 5.3 Chiffrement des clés fournisseurs

- AES-256-GCM, clé maître `ALEX_LLM_MASTER_KEY` (32 octets base64, environnement), `secret_kid` pour la
  rotation (plusieurs clés maîtres acceptées en lecture, une seule en écriture).
- Chaque clé d'un fournisseur (`llm_provider_key`, §5.6) est chiffrée séparément ; AAD = `provider_key.id` : un
  chiffré ne peut pas être recopié sur une autre clé ni un autre fournisseur.
- Démarrage refusé si des clés actives existent et que la clé maître manque.
- API admin : **écriture seule** ; la lecture renvoie un libellé, les 4 derniers caractères, l'état et les
  dates (pose, dernier usage, dernier échec).

### 5.4 API d'administration (complète)

Toutes sous `/admin/llm/**` (et `/admin/users/{userId}/llm-*`), rôle `ADMIN`, session + CSRF comme l'existant
(`SecurityConfig` : `/admin/**` → `hasRole("ADMIN")`). Erreurs RFC 9457 (`ApiException`), comme le reste de
l'admin. Chaque écriture est tracée dans `llm_admin_event` (qui, quoi, quand, avant/après, **sans secret**).

**Fournisseurs**

| Méthode | Route | Rôle |
|---|---|---|
| GET | `/admin/llm/providers` | Liste (nombre de clés actives, état de santé agrégé ; jamais de secret). |
| GET | `/admin/llm/providers/{id}` | Détail. |
| POST | `/admin/llm/providers` | Création (désactivé tant qu'aucune clé active n'existe). |
| PATCH | `/admin/llm/providers/{id}` | Modification (nom, zone, rétention, `base_url`, délais, `enabled`…). |
| GET | `/admin/llm/providers/{id}/keys` | Clés du fournisseur : libellé, rang, 4 derniers caractères, état, dernier usage, dernier échec (jamais la clé). |
| POST | `/admin/llm/providers/{id}/keys` | Ajoute une clé `{label, secret, priority, rpmLimit?}` (écriture seule, chiffrée). |
| PATCH | `/admin/llm/providers/{id}/keys/{keyId}` | Libellé, rang, limite, activation ; `secret` pour la remplacer (rotation chez le fournisseur). |
| DELETE | `/admin/llm/providers/{id}/keys/{keyId}` | Retire la clé (refusé si c'est la dernière active d'un fournisseur actif). |
| POST | `/admin/llm/providers/{id}/keys/{keyId}/test` | Teste **cette** clé (`GET /models` chez le fournisseur). |
| POST | `/admin/llm/providers/{id}/keys/{keyId}/health/reset` | Sort la clé de quarantaine. |
| DELETE | `/admin/llm/providers/{id}` | Suppression si aucune route ni aucun usage ne le référence ; sinon `409`, désactiver. |

**Routes (modèles)**

| Méthode | Route | Rôle |
|---|---|---|
| GET | `/admin/llm/models` | Liste triée par priorité, avec prix d'achat, marge, prix client, santé. |
| GET | `/admin/llm/models/{id}` | Détail. |
| POST | `/admin/llm/models` | Création (`priority` = dernier rang si absent, marge `13000` par défaut). |
| PATCH | `/admin/llm/models/{id}` | Modification. |
| DELETE | `/admin/llm/models/{id}` | Suppression si jamais utilisée ; sinon `409`, désactiver. |
| PUT | `/admin/llm/models/priorities` | Réordonne : `{"order": ["id1", "id2", …]}` (toutes les routes, une transaction). |
| PUT | `/admin/llm/models/{id}/default` | Raccourci : place la route au rang 1 (les autres glissent). |
| PATCH | `/admin/llm/models/margin` | `{marginBp, providerId?}` : aligne la marge de plusieurs routes. |
| GET | `/admin/llm/models/{id}/price-preview` | Prix d'achat, marge, prix client par offre (facteur d'offre appliqué). |

**Offres, change, limites et clés des comptes**

| Méthode | Route | Rôle |
|---|---|---|
| GET / POST | `/admin/llm/plans` | Liste / création. |
| GET / PATCH / DELETE | `/admin/llm/plans/{id}` | Détail / modification / suppression (refusée si un abonnement ou un accès y est rattaché). |
| GET / POST | `/admin/users/{userId}/llm-access` | Droits d'accès au routeur du compte / accord manuel `{planCode, validUntil?, reason}` (essai, partenaire) (§9.5). |
| DELETE | `/admin/users/{userId}/llm-access/{grantId}` | Retire un accès manuel (jamais un accès d'abonnement : résilier l'abonnement). |
| GET / POST | `/admin/llm/fx-rates` | Historique / nouveau taux daté. |
| GET / PUT / DELETE | `/admin/users/{userId}/llm-limits` | Surcharge du compte (budget, débit, UE, suspension, note). |
| GET | `/admin/users/{userId}/llm-usage` | Consommation du compte (période en cours + 12 périodes, détail des requêtes conservées). |
| GET | `/admin/users/{userId}/llm-keys` | Clés du compte (préfixe, dates, jamais la clé). |
| DELETE | `/admin/users/{userId}/llm-keys/{keyId}` | Révocation par l'admin (`revoked_reason = ADMIN`). |

**Supervision**

| Méthode | Route | Rôle |
|---|---|---|
| GET | `/admin/llm/usage?from&to&groupBy=model\|provider\|plan\|user\|day` | Agrégats : requêtes, tokens, coût d'achat, facturé, marge réalisée, taux de bascule. Tests admin à part. |
| GET | `/admin/llm/usage.csv?from&to` | Même chose en CSV (export comptable). |
| GET | `/admin/llm/health` | État de chaque route : `OK` / `QUARANTINED` (jusqu'à quand), échecs consécutifs, dernière erreur (code, pas de contenu), latence p50/p95 sur 1 h. |
| POST | `/admin/llm/models/{id}/health/reset` | Sort une route de quarantaine. |
| GET | `/admin/llm/alerts?from&to` | Alertes envoyées (utilisateurs et admins). |
| GET | `/admin/llm/events?from&to&target` | Journal des actions admin. |

**Tests** (aucun ne débite un compte ; leurs appels réels sont tracés `kind = ADMIN_TEST`)

| Méthode | Route | Ce qui est testé | Réponse |
|---|---|---|---|
| POST | `/admin/llm/providers/{id}/test` | Joignabilité, TLS, **clé valide** : `GET {base_url}/models` chez le fournisseur. Vérifie que chaque `upstream_model` des routes du fournisseur existe. | `{ok, httpStatus, latencyMs, upstreamModelCount, missingUpstreamModels: [...]}` |
| POST | `/admin/llm/models/{id}/test` | **Appel réel** de la route, **sans bascule** : `{prompt?, stream?, reasoningEffort?}`, défaut « Réponds uniquement : OK », `max_tokens` 16. Exerce le vrai chemin (sanitizer, relais SSE, lecture d'`usage`, tarification). | `{ok, httpStatus, latencyFirstByteMs, durationMs, usage, costMicroEur, billedMicroEur, reply}` (`reply` tronquée à 500 caractères, **renvoyée mais jamais stockée**). |
| POST | `/admin/llm/models/test-all` | Le test ci-dessus sur toutes les routes actives (2 en parallèle, 60 s max chacune). | Tableau des résultats ; à lancer après une modification de configuration. |
| POST | `/admin/llm/routing/simulate` | **Simulation sans appel** : `{userId?, plan?, model?: "auto", inputTokens?}` → l'ordre exact des routes qui seraient essayées. | `{candidates: [{id, priority, region}], excluded: [{id, reason: DISABLED\|PLAN\|REGION\|CONTEXT\|QUARANTINED\|NOT_FAILOVER_TARGET}]}` |
| POST | `/admin/llm/alerts/test` | `{template, locale}` : envoie à l'admin connecté un exemple de chaque e-mail d'alerte (vérification du rendu). | `202` |

Un test de route marqué en échec ne met pas la route en quarantaine (seul le trafic réel le fait) ; un test
réussi l'en sort.

### 5.5 Modèle par défaut, rang de priorité et bascule

**Modèle par défaut** : la route de plus petit `priority` parmi celles **accessibles au compte** (active, offre,
zone, fournisseur actif). Il n'y a pas de drapeau à part : l'ordre suffit, et un compte dont l'offre n'ouvre pas
toutes les routes a naturellement pour défaut la première qui lui est ouverte. `model: "auto"` (ou absent) le désigne.

**Liste des candidats** pour une requête :
1. la route demandée (ou la route par défaut pour `auto`) ;
2. puis les routes **de rang suivant** (`priority` plus grand), dans l'ordre, qui sont `failover_target`,
   actives, accessibles au compte, **dans la zone autorisée** et dont le `context_window` couvre l'entrée
   estimée ;
3. au plus `alex.llm.failover.max-attempts` (3) essais ; aucune bascule si `x-alex-failover: off`.

Les routes en quarantaine passent en fin de liste (essayées seulement si rien d'autre ne répond).

**Ce qui déclenche une bascule** — seulement **avant tout octet relayé au client** :

| Défaut du fournisseur | Bascule |
|---|---|
| Connexion refusée, DNS, TLS | Oui |
| Pas d'en-têtes HTTP dans `timeout_headers` (20 s, requêtes en streaming : un fournisseur sain répond 200 immédiatement) | Oui |
| HTTP 5xx | Oui |
| HTTP 429 (saturation) | D'abord **clé suivante** (§5.6), puis route suivante |
| HTTP 401 / 403 (notre clé refusée) | D'abord **clé suivante** sur la même route (§5.6) ; route suivante seulement quand toutes les clés du fournisseur sont refusées |
| HTTP 400, 404, 413, 422 (requête du client) | **Non** : l'erreur est rendue au client |
| Délai dépassé en **non-streaming** (réponse longue indiscernable d'une panne) | **Non** : `504` |
| Erreur **après** le premier octet relayé | **Non** : erreur SSE en fin de flux (§4.5) |

**Raisonnement** : si `reasoning_effort` (choisi ou préconisé) n'est pas autorisé sur la route de bascule, la
valeur **préconisée** de celle-ci s'applique (signalée dans `x-alex-reasoning-effort`).

**Facturation** : la requête est facturée au prix de la route **effectivement servie**, y compris quand elle est
plus chère que la route demandée (décision : bascule acceptée telle quelle, pas de plafond de prix). Pour ne pas dépasser le
budget sur une bascule vers une route plus chère, la réservation (§8.3) est calculée au **prix le plus élevé**
de la liste des candidats, puis régularisée au réel.

**Quarantaine** (disjoncteur, en mémoire — instance unique) : 3 échecs consécutifs d'une route → quarantaine
60 s, doublée à chaque nouvel échec jusqu'à 10 min ; à l'expiration, une requête d'essai : succès → `OK`,
échec → nouvelle quarantaine. Un redémarrage remet tout à `OK`. Les entrées/sorties de quarantaine sont
tracées et alimentent l'alerte admin (§10.2).

**Journal** : `llm_usage` enregistre la route demandée, la route servie, le nombre d'essais et le motif de
bascule.

### 5.6 Plusieurs clés par fournisseur (secours)

Toutes les requêtes de tous les clients passent par les **clés d'alex-app.fr** chez chaque fournisseur : 2 ou 3
clés par fournisseur pour une centaine de clients, pour survivre à la révocation ou à la saturation (limites par
clé : requêtes et tokens par minute) d'une clé.

- Table `llm_provider_key` : libellé (« principale », « secours 1 »), rang, secret chiffré, `rpm_limit`
  facultatif (limite connue chez le fournisseur), actif, dates.
- **Choix de la clé** : stratégie du fournisseur — `PRIORITY` : la première clé active hors quarantaine ;
  `ROUND_ROBIN` : tour à tour parmi les clés actives. Une clé qui atteint son `rpm_limit` (compteur mémoire) est
  sautée pour la requête.
- **Bascule de clé, avant la bascule de route** (§5.5) : sur `401`/`403` (clé révoquée) ou `429` (clé saturée), la
  **même route** est réessayée avec la clé suivante (au plus `alex.llm.failover.max-key-attempts` = 2), puis, si
  elles échouent toutes, bascule vers la route suivante. Une `5xx` ou un délai dépassé ne change pas de clé (la
  panne est chez le fournisseur, pas dans la clé) : bascule de route directe.
- **Quarantaine par clé** (même mécanique que les routes) : `401`/`403` → quarantaine longue (1 h) + e-mail admin
  `LLM_ADMIN_PROVIDER_KEY_REJECTED` (la clé est probablement révoquée) ; `429` répétés → quarantaine courte.
  Plus aucune clé utilisable → le fournisseur entier est en quarantaine (`LLM_ADMIN_ROUTE_DOWN`).
- **Journal** : `llm_usage.provider_key_id` (admin seulement) ; l'admin voit la consommation par clé (utile pour
  rapprocher les factures des fournisseurs).
- **Rotation sans coupure** : ajouter la nouvelle clé, la tester, la placer au rang 1, puis retirer l'ancienne.
- **Dimensionnement** (une centaine de clients, 2 streams simultanés chacun au plus) : ~200 connexions sortantes
  au maximum — threads virtuels, aucune connexion de base de données tenue pendant les appels (§8.3) : la
  machine actuelle suffit ; les limites à surveiller sont celles des fournisseurs, d'où les clés multiples.

---

## 6. Zone géographique

- Chaque requête est servie par un fournisseur dont la `region` est connue et journalisée dans `llm_usage`.
- `eu_only` est porté par l'**offre** (`llm_plan.eu_only`) et peut être **durci** par compte
  (`llm_user_limit.eu_only = true`) ; un compte ne peut pas l'assouplir si son offre l'impose.
- Effets : `/models` masque les routes hors UE ; `chat/completions` les refuse (`403 region_not_allowed`) ; le
  la **bascule** ne peut jamais sortir de la zone autorisée.
- Contrôle de cohérence : une route ouverte à une offre `eu_only` mais servie hors UE est signalée par l'API
  admin (avertissement, pas blocage).

---

## 7. Comptage des tokens

### 7.1 Source de vérité : `usage` du fournisseur

Champs OpenAI lus : `prompt_tokens`, `prompt_tokens_details.cached_tokens`, `completion_tokens`,
`completion_tokens_details.reasoning_tokens`.

Attention aux recouvrements : `cached_tokens` **fait partie** de `prompt_tokens`, `reasoning_tokens` **fait
partie** de `completion_tokens`.

```
input_billable  = prompt_tokens − cached_tokens
cached          = cached_tokens
output          = completion_tokens          (raisonnement inclus, stocké à part pour l'affichage)
```

Les fournisseurs qui facturent l'écriture de cache : colonne `cache_write_tokens` prévue, nulle en V1.

Le raisonnement étant au choix du client, son coût lui est imputé : c'est précisément ce que mesure
`completion_tokens`. La préconisation (§4.2) l'aide à choisir.

### 7.2 Cas d'échec

| Cas | Comptage |
|---|---|
| Erreur fournisseur avant le premier octet | Bascule à la route suivante (§5.5) ; si tout échoue : montant 0, réservation libérée, `FAILED`. |
| Client déconnecté pendant le stream | Appel fournisseur **annulé** ; tokens = input estimé + tokens de sortie comptés dans les chunks reçus, `ESTIMATED`. |
| Stream terminé sans chunk `usage` | Même estimation, `ESTIMATED`. |
| Arrêt de l'API pendant un stream (déploiement) | Voir §11.4 : attente bornée, sinon `ESTIMATED`. |
| Crash entre Tx 1 et Tx 2 | Tâche planifiée : lignes `PENDING` de plus de 15 min → montant = réservation, `ESTIMATED`, réservation libérée. |

---

## 8. Tarification, coefficient de marge et crédits

### 8.1 Principe

Chaque route a son **prix d'achat** (ce que le fournisseur nous facture, dans sa devise). Le client est débité
d'un **montant facturé** en euros :

```
cout_achat_eur = Σ(tokens × cost_*) × fx_rate(price_currency)              (notre coût)
facture_eur    = max( cout_achat_eur × margin × plan_factor , min_charge )  (crédits débités)
```

- **`margin`** — `llm_model.margin_bp`, **stocké en base à côté de la configuration de chaque route**. La marge
  globale de **×1,30** est la valeur par défaut de la colonne (`DEFAULT 13000`) : toute route créée la reçoit,
  l'admin l'ajuste route par route. Pas de valeur cachée dans la configuration de l'application, pas de
  résolution en cascade : la marge appliquée est celle qu'on lit sur la route.
- **Changer la marge globale** = modifier le défaut de colonne (migration) et, si voulu, aligner les routes
  existantes (`PATCH /admin/llm/models/margin` : applique une valeur à toutes les routes ou à celles d'un
  fournisseur, tracé dans `llm_admin_event`).
- **`plan_factor`** — `llm_plan.price_factor_bp`, `10000` (×1,00) par défaut : remise ou majoration propre à
  une offre (ex. ×0,90 pour un cabinet), sans toucher aux routes.
- **`fx_rate`** — taux saisi par l'admin dans `llm_fx_rate` (`EUR` = 1 implicite), le plus récent dont
  `valid_from ≤ now`. Pas d'appel à un service de change externe.
- **`min_charge`** — plancher par requête réussie (couvre les frais fixes des très petites requêtes), 0 par
  défaut.

Les coefficients sont des **entiers en points de base** (`10000` = ×1) : aucun flottant. Calcul en
`BigDecimal`, un **seul arrondi** final, au micro-euro supérieur (`RoundingMode.CEILING`), pour le coût
d'achat comme pour le montant facturé.

Contrainte : `margin_bp ≥ 10000` (jamais de vente à perte par erreur de saisie) ; `price_factor_bp` entre
`5000` et `20000`, et l'API admin refuse toute combinaison `margin_bp × price_factor_bp < 10000 × 10000` (une
remise d'offre ne doit pas non plus faire vendre à perte). L'admin voit, pour chaque route, le prix d'achat, la marge et le prix client (`price-preview`).

### 8.2 Ce qui est stocké par requête (`llm_usage`)

Tokens, `cost_micro_eur` (achat), `billed_micro_eur` (débité), et l'instantané des paramètres :
`margin_bp`, `plan_factor_bp`, `fx_rate_micro`,
`price_currency`. Une requête est ainsi **recalculable et auditable** à l'identique, même après changement de
tarif. Les agrégats admin donnent **coût, facturé et marge réalisée** par route, fournisseur, offre et mois.

Les montants sont **hors taxes** ; la TVA relève de la facturation (hors périmètre).

### 8.3 Réservation puis régularisation (même principe que `backup_usage.reserved_bytes`)

1. **Tx 1 (courte)** : `SELECT … FOR UPDATE` sur `llm_usage_period` (période en cours du compte) **puis** sur
   `llm_wallet` — toujours dans cet ordre (pas d'interblocage). Estimation pessimiste :
   `input_est = ceil(octets UTF-8 du corps / 3)`, `output_max = max_tokens plafonné`.
   `reserve = facture(input_est, 0, output_max)` (**marge incluse**, au prix du candidat le plus cher, §5.5).
   Disponible = crédits inclus restants + portefeuille disponible (§20.3). Insuffisant → `429 insufficient_quota`.
   Sinon la réservation est posée d'abord sur les crédits inclus, le reste sur le portefeuille ; ligne
   `llm_usage` à l'état `PENDING`.
2. **Appel fournisseur** sans connexion DB tenue (pool de 5 partagé avec mcp).
3. **Tx 2 (courte)** : montants réels ; consommation **d'abord sur les crédits inclus**, puis sur les lots du
   portefeuille par **date d'expiration croissante** (mouvements `CONSUME` du grand livre, §20.3) ; réservations
   libérées ; ligne → `DONE` / `FAILED` / `ESTIMATED` ; **contrôle des seuils d'alerte** (§10), même transaction.

Dépassement possible : borné par l'erreur d'estimation de la seule requête en cours, jamais par `max_tokens`.

### 8.4 Période

Une **période** porte les crédits inclus de l'offre ; elle est renouvelée à son terme (§20.2). Par défaut : mois
calendaire, fuseau `Europe/Paris` (horloge `TimeConfig`) ; avec un abonnement payant : la période de facturation
de l'abonnement. `llm_usage_period` est créée à la première
requête de la période (ou au renouvellement d'un abonnement).

---

## 9. Offres, limites et clés API

### 9.1 `llm_plan`

| Colonne | Exemple |
|---|---|
| `code` unique | `ia-essentiel`, `ia-cabinet`, `ia-essai` |
| `monthly_budget_micro_eur` | 2 000 000 (2 €) |
| `price_factor_bp` | 10000 |
| `requests_per_minute` | 20 |
| `concurrent_streams` | 2 |
| `max_request_bytes` | 1 048 576 |
| `eu_only` | true |
| `alert_thresholds` int[] | `{80,100}` |

Résolution : l'offre du **droit d'accès actif** (§9.5) — abonnement, sinon accès manuel —, puis la surcharge
(§9.2). Pas de droit actif → pas d'offre : le routeur refuse (`403 llm_access_required`).

### 9.2 `llm_user_limit` (surcharge facultative, une ligne par compte)

`monthly_budget_micro_eur`, `requests_per_minute`, `concurrent_streams` (null = valeur de l'offre),
`eu_only` (ne peut que durcir), `suspended` (bloque tout), `alerts_opt_out` (désactive les seuils < 100 % ;
l'e-mail « budget épuisé » reste envoyé), `note` (motif admin).

### 9.3 Mise en œuvre des limites

- **Débit** : `RateLimiter` existant, clé `llm:rpm:<user_id>` (instance unique : mémoire suffisante).
- **Streams simultanés** : compteur mémoire par compte, libéré dans un `finally`.
- **Budget** : base de données (§8.3), seule limite qui survit à un redémarrage.

### 9.4 Clés API des utilisateurs

Deux sortes de clés, même format, même vérification (détail de l'intégration et de la sécurité : §19) :

| | `PERSONAL` (clé personnelle) | `DEVICE` (clé d'appareil) |
|---|---|---|
| Créée par | l'utilisateur, sur le site (`/compte`) | le **plugin**, via sa session DPoP (`alex-desktop`) |
| Affichée | **une seule fois**, à la création | **jamais** : remise au plugin, qui la range lui-même |
| Liée à | le compte | l'**appareil** (`oauth_grant`) : révoquée avec lui |
| Expiration | choisie (30 / 90 / 365 jours, défaut 90) | 90 jours, **rotation automatique** par le plugin |
| Usage | autres clients OpenAI (Continue, scripts…) | Copilot / OpenCode configurés par le plugin |

- **Format** : `alx_` + 32 octets aléatoires en base64url (43 car.) + `_` + somme de contrôle CRC32 (6 car.
  base62). 256 bits d'entropie : un **SHA-256** suffit (pas de bcrypt). Le préfixe fixe et la somme de contrôle
  permettent de **reconnaître une clé fuitée** (dépôts publics, logs : scanners de secrets) et de rejeter une
  faute de frappe sans requête en base.
- **Stockage serveur** : seulement `SHA-256(clé)` et un préfixe affichable (`alx_AbCd…`). La clé en clair n'existe
  que dans la réponse de création.
- **Limites par clé** (facultatives) : sous-budget mensuel (`monthly_budget_micro_eur`, plafonné par celui du
  compte) et liste de routes permises (`allowed_routes`). Utile pour un cabinet : un poste, un budget.
- Maximum 10 clés actives par compte (appareils compris).
- Création réservée aux comptes à e-mail vérifié et `LLM_ROUTER`.
- **Perte de `LLM_ROUTER`** (fin d'abonnement) : les clés **ne sont pas révoquées** mais refusées
  (`403 llm_access_required`) tant que le rôle manque ; elles refonctionnent à la réactivation.
- **Révocation automatique** : suppression du compte, et pour une clé d'appareil
  la révocation de l'appareil (déconnexion, révocation depuis le site, changement de mot de passe : les mêmes
  motifs que `oauth_grant`). Pas de révocation des clés personnelles au changement de mot de passe (une clé
  n'est pas une session) ; l'e-mail de changement de mot de passe rappelle comment les révoquer.
- **Vérification** (`LlmKeyFilter`) : contrôle du format et de la somme → hachage → lookup indexé → contrôles
  (révoquée, expirée, appareil révoqué, compte verrouillé ou supprimé, `suspended`). Cache mémoire 30 s ; une
  révocation vide l'entrée (délai de prise d'effet : immédiat sur l'instance).

Routes compte (session + CSRF) :

```
GET    /account/llm/keys            liste (préfixe, nom, sorte, appareil, dates, dernier usage — jamais la clé)
POST   /account/llm/keys            {name, expiresInDays, monthlyBudgetMicroEur?, allowedRoutes?}
                                    → {id, key}  (clé affichée une seule fois)
PATCH  /account/llm/keys/{id}       {name?, monthlyBudgetMicroEur?, allowedRoutes?}
DELETE /account/llm/keys/{id}       révocation (clé personnelle ou d'appareil)
GET    /account/llm/usage           même contenu que /llm/v1/usage + historique 12 mois, ventilé par clé
PUT    /account/llm/alerts          {optOut: boolean}
```

Routes de l'appareil (jeton DPoP `alex-desktop`, filtre existant sur `/desktop/v1/*`) : voir §19.3.

### 9.5 Rôle `LLM_ROUTER` et mode BYOK

Le routeur est une **option** : un cabinet peut utiliser l'assistant avec **sa propre clé** chez un fournisseur
(BYOK, *bring your own key* — c'est le fonctionnement actuel du plugin avec une clé Mistral) ; pour lui, le
routeur est inactif : aucune clé `alx_`, aucun comptage, aucune alerte.

**Droit d'accès** (`llm_access_grant`) : une ligne par source d'accès.

| Source | Créé par | Offre | Fin |
|---|---|---|---|
| `SUBSCRIPTION` | l'événement `SUBSCRIPTION_ACTIVATED` (§20.9) | celle de l'abonnement | résiliation effective, ou fin de la grâce d'un impayé |
| `ADMIN` | `POST /admin/users/{id}/llm-access` (essai, partenaire, geste) | choisie par l'admin | `valid_until` ou retrait manuel |

**Le rôle suit les droits** : `LLM_ROUTER` est présent dans `app_user.roles` **si et seulement si** au moins un
droit est actif. Un seul composant (`LlmAccess.sync(userId)`) l'ajoute ou le retire, appelé à chaque création,
fin ou retrait de droit, et par une tâche quotidienne (droits arrivés à `valid_until`). Le rôle ne se pose pas à
la main : `PUT /admin/users/{id}/roles` refuse `LLM_ROUTER` (`400`, « passer par llm-access »).

**Point d'attention sur l'existant** : aujourd'hui, retirer un rôle (`AdminService.setRoles`) **déconnecte tous
les appareils** du compte (`revokeAllForUser(…, "ROLES_CHANGED")`), parce que les jetons portent les rôles. Pour
`LLM_ROUTER` ce serait disproportionné (une fin d'abonnement IA couperait l'OCR et la sauvegarde) : `sync` modifie
le rôle **sans révoquer les appareils**. C'est sans risque : la clé `alx_` est vérifiée en base à chaque requête
(§9.4), et un jeton DPoP de la ressource `llm` qui porterait encore le rôle expire en 5 minutes.

**Ce que le rôle ouvre** :
- les routes `/llm/v1/**` (clé `alx_` d'un compte `LLM_ROUTER`) ;
- la ressource OAuth `https://api.alex-app.fr/llm` (clé d'appareil, §19.3) ;
- la création de clés personnelles et l'achat de recharges.

**Ce que la souscription exige** : rôle `CUSTOMER` ou `FREEBIE` (compte alex-app.fr existant), e-mail vérifié,
profil de facturation complet.

**Changement d'offre et périodes** : le rôle ne porte aucune offre ; c'est le droit qui la porte. Un passage
`FREEBIE` → `CUSTOMER` ne change rien au routeur. Un changement d'abonnement suit §20.9.

**À la perte du rôle** : clés conservées mais refusées ; **portefeuille conservé** (les lots expirent à leur
date, utilisables à nouveau si l'accès revient avant) ; e-mail `LLM_ACCESS_ENDED` rappelant le solde et sa date
d'expiration. À écrire dans les CGV.

**Côté plugin** : `GET /desktop/v1/llm/config` répond `403 llm_access_required` sans le rôle → le plugin propose
le mode BYOK (configuration actuelle de Copilot avec la clé du cabinet) ou l'abonnement (lien vers le site).

---

## 10. Alertes e-mail de consommation (V1)

Même mécanique que les alertes de quota du backup (`BackupAlerts`, `backup_alert`, `Outbox`).

### 10.1 Alertes utilisateur

- **Déclenchement** : en Tx 2 (§8.3), quand `spent` franchit un seuil de `alert_thresholds` de l'offre
  (`spent_avant < seuil ≤ spent_après`), et en Tx 1 lors d'un refus `insufficient_quota` si le seuil 100 % n'a
  pas encore été signalé.
- **Unicité** : une seule fois par compte, période et seuil — table `llm_alert (user_id, period_start, threshold)` avec
  clé primaire ; `INSERT … ON CONFLICT DO NOTHING` puis envoi seulement si une ligne a été insérée.
- **Envoi** : `Outbox.enqueue` dans la même transaction (pas d'e-mail pour une régularisation annulée).
- **Modèles** (`Outbox.Template` + `MailTemplates`, fr/en) :
  - `LLM_BUDGET_THRESHOLD` : « Vous avez utilisé 80 % de votre crédit IA de janvier (8,00 € sur 10,00 €) » —
    seuil, montants, date de renouvellement, lien vers `/compte`.
  - `LLM_BUDGET_REACHED` : « Votre crédit IA de janvier est épuisé » — date de renouvellement, contact pour
    augmenter la limite.
- **Sécurité** (toujours envoyés, non désactivables) : `LLM_KEY_CREATED` à chaque création de clé
  **personnelle** (nom, préfixe, date, lien pour la révoquer) ; les clés d'appareil sont couvertes par l'e-mail
  d'autorisation d'appareil existant.
- **Avec un portefeuille** (§20) : les seuils portent sur les **crédits inclus** de la période ; à 100 %, l'e-mail
  indique que la consommation continue sur les crédits achetés (`LLM_ALLOWANCE_USED`) au lieu de « budget
  épuisé ». Alerte supplémentaire `LLM_WALLET_LOW` quand le portefeuille passe sous 10 % du dernier achat (une
  fois par lot), et `LLM_BUDGET_REACHED` quand inclus **et** portefeuille sont épuisés.
- **Désactivation** : `alerts_opt_out` coupe les seuils < 100 % ; l'e-mail 100 % reste (information de
  service).
- **Changement de budget en cours de mois** : les seuils sont évalués sur le nouveau budget ; un seuil déjà
  envoyé n'est pas renvoyé.

### 10.2 Alertes admins

- `LLM_ADMIN_SPEND` : la dépense d'achat globale du mois franchit `alex.llm.admin-spend-alert-eur` (et chacun
  de ses multiples), une fois par palier (`llm_alert` avec `user_id` nul / table dédiée).
- `LLM_ADMIN_ROUTE_DOWN` : une route ou un fournisseur entre en quarantaine (§5.5) — en particulier une clé
  refusée (401/403) ; au plus un e-mail par route et par heure, avec le nombre de bascules effectuées.
- `LLM_ADMIN_NO_ROUTE` : une requête n'a trouvé aucune route utilisable (`503 no_route_available`) ; au plus un
  e-mail par heure.
- Destinataires : comptes `ADMIN` (comme `OPS_DB_BACKUP_MISSING`).

---

## 11. Streams longs : chaîne de délais et reverse proxy

Les modèles de raisonnement peuvent rester **plusieurs minutes sans émettre de token** avant de répondre ; un
seul maillon trop court (proxy, Tomcat, client) coupe la réponse — et la requête est quand même facturée par
le fournisseur. Chaque maillon doit donc être plus long que celui qu'il protège.

### 11.1 Chaîne de délais

| Maillon | Réglage | Valeur |
|---|---|---|
| Fournisseur → API (en-têtes HTTP, streaming — critère de bascule) | `llm_provider.timeout_headers` | 20 s |
| Fournisseur → API (premier octet) | `llm_provider.timeout_first_byte` | 300 s |
| Fournisseur → API (silence entre deux octets) | `llm_provider.timeout_idle` | 120 s |
| Durée totale d'une requête | `alex.llm.max-duration` | 10 min |
| Keep-alive SSE vers le client | `alex.llm.sse-keepalive` | 15 s |
| Spring MVC async (`StreamingResponseBody`) | `spring.mvc.async.request-timeout` | **11 min** (défaut Tomcat : 30 s — coupe tout stream long) |
| Reverse proxy (lecture de la réponse) | Caddy / nginx (§11.2, §11.3) | ≥ 11 min |
| Arrêt gracieux de l'API | `spring.lifecycle.timeout-per-shutdown-phase` + `stop_grace_period` Compose | §11.4 |

**Keep-alive** : tant que le fournisseur est silencieux, l'API émet toutes les 15 s une ligne de commentaire
SSE (`: keep-alive\n\n`), ignorée par les clients OpenAI. Cela garde la connexion vivante à travers les
intermédiaires (proxies d'entreprise, CDN à délai d'inactivité de ~100 s) et permet de détecter plus tôt un
client parti (l'écriture échoue → annulation amont).

**Non-streaming** : aucun octet ne peut partir avant la réponse complète ; seule la chaîne de délais protège.
Recommandation documentée (OpenAPI + plugin) : **toujours `stream: true`** pour les routes à raisonnement.

**En-têtes de réponse SSE** posés par l'API : `Content-Type: text/event-stream`, `Cache-Control: no-cache`,
`X-Accel-Buffering: no` (désactive le buffering nginx réponse par réponse ; sans effet sur Caddy).

### 11.2 Caddy (edge, `deploy/caddy/www.caddy`)

Problèmes à traiter dans la configuration actuelle :

1. `encode zstd gzip` au niveau du site s'applique aussi à `text/event-stream` : le compresseur peut retenir
   des chunks. **Exclure `/api/llm/*` de la compression.**
2. `reverse_proxy` relaie le SSE immédiatement, mais le rendre **explicite** (`flush_interval -1`) évite toute
   régression.
3. **`caddy reload`** (fait par `deploy/install.sh` / autodeploy) ferme par défaut les connexions en cours des
   anciens handlers : `stream_close_delay` les laisse finir.
4. Taille des corps : limiter explicitement (`request_body max_size`).

Proposition pour le bloc `www.alex-app.fr` (idem pour `api.alex-app.fr`, chemin `/llm/*` avant réécriture —
la réécriture `/api{uri}` s'applique avant `handle`, donc le même matcher `/api/llm/*` convient) :

```caddyfile
www.alex-app.fr {
	# Pas de compression pour le routeur de modèles (SSE) ; tout le reste inchangé.
	@compressible not path /api/llm/*
	encode @compressible zstd gzip

	header { … inchangé … }

	handle /api/llm/* {
		request_body {
			max_size 4MB
		}
		reverse_proxy alex-api:8080 {
			flush_interval -1
			# Garde les streams en cours lors d'un `caddy reload` (déploiement), au plus 11 min.
			stream_close_delay 11m
			transport http {
				dial_timeout 5s
				# Le non-streaming n'envoie ses en-têtes qu'à la fin : laisser toute la durée maximale.
				response_header_timeout 11m
			}
		}
	}

	handle /api/* {
		reverse_proxy alex-api:8080
	}
	…
}
```

Points à vérifier côté edge (pas à nous, géré par Ansible PianoML) : aucune option globale
`servers { timeouts { write … } }` inférieure à 11 min (par défaut Caddy n'en a pas). Toujours
`caddy validate` avant `caddy reload` (DEPLOY.md).

Local (`frontend/Caddyfile`, saut `/api/*` vers l'API) : même exclusion de `encode` et `flush_interval -1`,
pour que le développement reproduise la production.

### 11.3 nginx (si un hébergement ou un client l'interpose)

Configuration de référence, à placer dans `DEPLOY.md` :

```nginx
location /api/llm/ {
    proxy_pass http://alex-api:8080;
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;

    proxy_buffering off;          # SSE : relayer chaque événement immédiatement
    proxy_cache off;
    gzip off;                     # pas de compression du flux
    chunked_transfer_encoding on;

    proxy_connect_timeout 5s;
    proxy_read_timeout 660s;      # ≥ durée maximale d'une requête (défaut : 60 s)
    proxy_send_timeout 660s;
    send_timeout 660s;

    client_max_body_size 4m;
}
```

Les défauts de nginx (`proxy_read_timeout 60s`, buffering actif, gzip) cassent les streams longs : les trois
lignes commentées sont indispensables.

### 11.4 Déploiement pendant un stream

- `server.shutdown: graceful` est déjà actif ; régler `spring.lifecycle.timeout-per-shutdown-phase: 2m` et
  `stop_grace_period: 150s` sur le service `api` (`docker-compose.prod.yml`).
- À l'arrêt, l'API cesse d'accepter de nouvelles requêtes LLM et laisse 2 minutes aux streams en cours ; ceux
  qui restent sont coupés proprement (dernier événement `error` `server_restarting`) et comptés `ESTIMATED`.
- 2 minutes plutôt que 11 : un déploiement ne doit pas être bloqué par une requête de 10 minutes ; c'est un
  compromis assumé, à revoir si les déploiements deviennent fréquents en journée.

---

## 12. Proxy : autres détails techniques

- **Client HTTP** : `java.net.http.HttpClient` (HTTP/2, virtual threads déjà activés), un client par
  fournisseur, `connectTimeout` 10 s.
- **Relais SSE** : lecture ligne à ligne, relais **octet pour octet**, `flush` à chaque événement ; chaque
  `data:` est inspecté seulement pour `usage` et pour compter les tokens de secours. Aucune réécriture.
- **Annulation** : écriture client en échec (`IOException`) → `cancel` de la requête amont.
- **Bascule** : règles du §5.5 ; la durée totale (`max-duration`) couvre l'ensemble des essais.
- **En-têtes** : rien du client n'est transmis à l'amont hormis `Content-Type` ; `Authorization` = clé du
  fournisseur.
- **Taille** : corps limité à `max_request_bytes` de l'offre (le proxy coupe à 4 MB en amont).
- **Compression Spring** : la config actuelle ne compresse que le JSON, pas `text/event-stream` : OK.

---

## 13. Sécurité et RGPD

- **Aucun contenu stocké ni journalisé** (prompt, réponse, appels d'outils) : `llm_usage` ne contient que des
  métadonnées. Logs applicatifs : jamais de corps, même en `DEBUG` ; un test d'intégration vérifie qu'un
  marqueur placé dans un prompt n'apparaît ni en base ni dans les logs capturés.
- **Pseudonymisation** du `user` envoyé au fournisseur (§4.3).
- **SSRF** : `base_url` en https, résolution DNS refusant les plages privées/loopback/link-local.
- **Secrets** : clés fournisseurs chiffrées (§5.3), clés utilisateurs hachées (§9.4).
- **Rétention du journal détaillé** (`llm_usage`, une ligne par requête, sans contenu), purgé chaque nuit par
  `RetentionJob` :
  - **Compte actif : 3 mois glissants.** Les lignes de plus de 3 mois sont purgées.
  - **Compte inactif : conservé 6 mois, au cas où** (contestation, retour du client). Quand un client cesse
    toute activité, ses 3 derniers mois de journal sont **figés** et gardés jusqu'à 6 mois après sa dernière
    activité, puis supprimés.
  - Dernière activité = la plus récente entre la dernière requête LLM (`max(llm_usage.created_at)`) et la
    dernière connexion au site (`app_user.last_login_at`).
  - Une seule règle SQL couvre les deux cas — une ligne est supprimée si :
    `created_at < derniere_activite − 3 mois` **ou** `derniere_activite < now − 6 mois`.
    Pour un compte actif (`derniere_activite ≈ now`), c'est la purge à 3 mois ; pour un compte inactif, rien ne
    bouge avant 6 mois d'inactivité. (Un simple seuil « 6 mois pour les lignes d'un compte inactif » ne
    garderait presque rien : les lignes auraient déjà été purgées pendant les 3 mois où le compte était
    encore considéré actif.)
  - Un compte inactif qui redevient actif retrouve la purge à 3 mois glissants à la passe suivante.
  - Les lignes `PENDING` ne sont jamais purgées (elles sont d'abord régularisées par `PendingSweeper`).
  - Les **agrégats mensuels** (`llm_usage_period`) ne sont pas concernés : ils servent à l'historique du compte
    et à la facturation. Suppression du compte → tout est supprimé (`ON DELETE CASCADE`), sauf obligations
    comptables à traiter par la future facturation.
  - Durées réglables : `alex.llm.retention.history: 90d` (historique gardé avant la dernière activité),
    `alex.llm.retention.after-last-activity: 180d` (conservation d'un compte inactif).
  - Logs applicatifs (stdout) : ils ne contiennent ni contenu ni clé ; leur rotation relève de Docker, hors de
    cette règle.
- **Juridique** (hors code) : CGU (usage de l'IA, crédits, limites), registre des sous-traitants alimenté par
  `llm_provider.legal_entity/country/region/data_retention`.

---

## 14. Schéma (brouillon de `V2__model_router.sql`)

```sql
CREATE TABLE llm_provider (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE CHECK (code ~ '^[a-z0-9][a-z0-9-]{1,63}$'),
    display_name text NOT NULL,
    legal_entity text NOT NULL,
    country text NOT NULL CHECK (country ~ '^[A-Z]{2}$'),
    region text NOT NULL CHECK (region IN ('FR', 'EU', 'US', 'OTHER')),
    data_retention text,
    dialect text NOT NULL DEFAULT 'OPENAI' CHECK (dialect IN ('OPENAI')),
    base_url text NOT NULL CHECK (base_url ~ '^https://'),
    key_strategy text NOT NULL DEFAULT 'PRIORITY' CHECK (key_strategy IN ('PRIORITY', 'ROUND_ROBIN')),
    price_currency text NOT NULL DEFAULT 'EUR' CHECK (price_currency IN ('EUR', 'USD')),
    timeout_headers interval NOT NULL DEFAULT '20 seconds',
    timeout_first_byte interval NOT NULL DEFAULT '300 seconds',
    timeout_idle interval NOT NULL DEFAULT '120 seconds',
    enabled boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE llm_provider_key (                 -- clés d'alex-app.fr chez le fournisseur (§5.6)
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    provider_id uuid NOT NULL REFERENCES llm_provider(id) ON DELETE CASCADE,
    label text NOT NULL CHECK (length(label) BETWEEN 1 AND 64),
    priority integer NOT NULL CHECK (priority > 0),
    secret_ciphertext bytea NOT NULL,
    secret_kid text NOT NULL,
    secret_last4 text NOT NULL,
    rpm_limit integer CHECK (rpm_limit > 0),
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    rotated_at timestamptz,
    last_used_at timestamptz,
    last_failure_at timestamptz,
    last_failure_code text,
    UNIQUE (provider_id, priority)
);

CREATE TABLE llm_model (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    route_id text NOT NULL UNIQUE CHECK (route_id ~ '^[a-z0-9][a-z0-9.-]{1,63}$'),
    display_name text NOT NULL,
    description text,
    provider_id uuid NOT NULL REFERENCES llm_provider(id),
    upstream_model text NOT NULL,
    recommended_reasoning_effort text,
    allowed_reasoning_efforts text[] NOT NULL DEFAULT '{}',
    max_output_tokens integer NOT NULL CHECK (max_output_tokens > 0),
    context_window integer NOT NULL CHECK (context_window > 0),
    extra_params jsonb NOT NULL DEFAULT '{}'::jsonb,
    cost_input bigint NOT NULL CHECK (cost_input >= 0),
    cost_cached_input bigint NOT NULL CHECK (cost_cached_input >= 0),
    cost_output bigint NOT NULL CHECK (cost_output >= 0),
    margin_bp integer NOT NULL DEFAULT 13000 CHECK (margin_bp >= 10000),   -- marge globale ×1,30
    min_charge_micro_eur bigint NOT NULL DEFAULT 0 CHECK (min_charge_micro_eur >= 0),
    allowed_plans text[] NOT NULL DEFAULT '{}',          -- codes d'offres ; vide = toutes
    priority integer NOT NULL CHECK (priority > 0),
    failover_target boolean NOT NULL DEFAULT true,
    enabled boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (allowed_reasoning_efforts <@ ARRAY['none', 'minimal', 'low', 'medium', 'high', 'xhigh']),
    CHECK ((cardinality(allowed_reasoning_efforts) = 0) = (recommended_reasoning_effort IS NULL)),
    CHECK (recommended_reasoning_effort IS NULL OR recommended_reasoning_effort = ANY (allowed_reasoning_efforts)),
    -- vérifiée en fin de transaction : PUT /admin/llm/models/priorities réordonne tout d'un coup
    CONSTRAINT llm_model_priority_unique UNIQUE (priority) DEFERRABLE INITIALLY DEFERRED
);

CREATE TABLE llm_fx_rate (
    currency text NOT NULL CHECK (currency IN ('USD')),
    valid_from timestamptz NOT NULL,
    eur_per_unit_micro bigint NOT NULL CHECK (eur_per_unit_micro > 0),   -- 1 USD = 0,92 € → 920000
    created_by uuid NOT NULL REFERENCES app_user(id),
    PRIMARY KEY (currency, valid_from)
);

CREATE TABLE llm_plan (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE,
    monthly_budget_micro_eur bigint NOT NULL CHECK (monthly_budget_micro_eur >= 0),
    price_factor_bp integer NOT NULL DEFAULT 10000 CHECK (price_factor_bp BETWEEN 5000 AND 20000),
    requests_per_minute integer NOT NULL CHECK (requests_per_minute > 0),
    concurrent_streams integer NOT NULL CHECK (concurrent_streams > 0),
    max_request_bytes integer NOT NULL CHECK (max_request_bytes > 0),
    eu_only boolean NOT NULL DEFAULT true,
    alert_thresholds integer[] NOT NULL DEFAULT '{80,100}'
        CHECK (alert_thresholds <@ ARRAY[50, 75, 80, 90, 95, 100] AND 100 = ANY (alert_thresholds)),
    -- offre vendable par abonnement (§20.9) ; non vendable = accordée par l'admin seulement (essai, partenaire)
    display_name text,
    price_ht_cents integer CHECK (price_ht_cents >= 0),
    billing_interval text CHECK (billing_interval IN ('MONTH', 'YEAR')),
    external_price_ref text,                    -- identifiant du prix chez le prestataire (ex. price_… Stripe)
    purchasable boolean NOT NULL DEFAULT false,
    CHECK (NOT purchasable OR (price_ht_cents IS NOT NULL AND billing_interval IS NOT NULL AND external_price_ref IS NOT NULL))
);

CREATE TABLE llm_user_limit (
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    monthly_budget_micro_eur bigint CHECK (monthly_budget_micro_eur >= 0),
    requests_per_minute integer CHECK (requests_per_minute > 0),
    concurrent_streams integer CHECK (concurrent_streams > 0),
    eu_only boolean,
    suspended boolean NOT NULL DEFAULT false,
    alerts_opt_out boolean NOT NULL DEFAULT false,
    note text,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE llm_api_key (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    name text NOT NULL CHECK (length(name) BETWEEN 1 AND 64),
    key_hash bytea NOT NULL UNIQUE CHECK (octet_length(key_hash) = 32),
    key_prefix text NOT NULL,
    kind text NOT NULL CHECK (kind IN ('PERSONAL', 'DEVICE')),
    grant_id uuid REFERENCES oauth_grant(id) ON DELETE CASCADE,        -- clé d'appareil
    replaces_id uuid REFERENCES llm_api_key(id) ON DELETE SET NULL,     -- rotation
    monthly_budget_micro_eur bigint CHECK (monthly_budget_micro_eur >= 0),
    allowed_routes text[],
    created_at timestamptz NOT NULL DEFAULT now(),
    last_used_at timestamptz,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    revoked_reason text CHECK (revoked_reason IN ('USER', 'ADMIN', 'ACCOUNT_DELETED',
                                                  'DEVICE_REVOKED', 'ROTATED')),
    CHECK ((kind = 'DEVICE') = (grant_id IS NOT NULL))
);
-- une seule clé d'appareil active par appareil (hors période de recouvrement d'une rotation)
CREATE INDEX llm_api_key_grant ON llm_api_key (grant_id) WHERE revoked_at IS NULL;

CREATE TABLE llm_usage_period (
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    period_start timestamptz NOT NULL,
    period_end timestamptz NOT NULL,
    source text NOT NULL CHECK (source IN ('CALENDAR', 'SUBSCRIPTION')),
    plan_id uuid REFERENCES llm_plan(id),                                      -- offre de la période
    allowance_micro_eur bigint NOT NULL CHECK (allowance_micro_eur >= 0),     -- crédits inclus (figés)
    spent_micro_eur bigint NOT NULL DEFAULT 0 CHECK (spent_micro_eur >= 0),     -- facturé (inclus + portefeuille)
    allowance_spent_micro_eur bigint NOT NULL DEFAULT 0,                        -- part prise sur les crédits inclus
    cost_micro_eur bigint NOT NULL DEFAULT 0 CHECK (cost_micro_eur >= 0),       -- achat
    reserved_micro_eur bigint NOT NULL DEFAULT 0 CHECK (reserved_micro_eur >= 0),
    requests integer NOT NULL DEFAULT 0,
    input_tokens bigint NOT NULL DEFAULT 0,
    cached_input_tokens bigint NOT NULL DEFAULT 0,
    output_tokens bigint NOT NULL DEFAULT 0,
    reasoning_tokens bigint NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, period_start),
    CHECK (period_end > period_start),
    CHECK (allowance_spent_micro_eur <= allowance_micro_eur)
);

-- sous-budget par clé (§9.4) : même réservation que le compte, sur la ligne de la clé
CREATE TABLE llm_key_usage_period (
    api_key_id uuid NOT NULL REFERENCES llm_api_key(id) ON DELETE CASCADE,
    period_start timestamptz NOT NULL,
    spent_micro_eur bigint NOT NULL DEFAULT 0,
    reserved_micro_eur bigint NOT NULL DEFAULT 0,
    PRIMARY KEY (api_key_id, period_start)
);

CREATE TABLE llm_usage (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    api_key_id uuid REFERENCES llm_api_key(id) ON DELETE SET NULL,
    kind text NOT NULL DEFAULT 'CLIENT' CHECK (kind IN ('CLIENT', 'ADMIN_TEST')),   -- tests : jamais débités
    requested_model_id uuid REFERENCES llm_model(id),                                -- null pour "auto"
    model_id uuid NOT NULL REFERENCES llm_model(id),                                 -- route servie
    provider_id uuid NOT NULL REFERENCES llm_provider(id),
    provider_key_id uuid REFERENCES llm_provider_key(id) ON DELETE SET NULL,      -- admin seulement
    attempts smallint NOT NULL DEFAULT 1 CHECK (attempts BETWEEN 1 AND 10),
    failover_reason text CHECK (failover_reason IN ('CONNECT', 'TIMEOUT', 'HTTP_5XX', 'HTTP_429', 'AUTH', 'QUARANTINED')),
    region text NOT NULL,
    upstream_model text NOT NULL,
    reasoning_effort text,
    status text NOT NULL CHECK (status IN ('PENDING', 'DONE', 'FAILED', 'ESTIMATED')),
    stream boolean NOT NULL,
    reserved_micro_eur bigint NOT NULL,
    cost_micro_eur bigint,
    billed_micro_eur bigint,
    margin_bp integer NOT NULL,
    plan_factor_bp integer NOT NULL,
    price_currency text NOT NULL,
    fx_rate_micro bigint NOT NULL,
    input_tokens integer, cached_input_tokens integer,
    output_tokens integer, reasoning_tokens integer, cache_write_tokens integer,
    upstream_status integer,
    upstream_request_id text,
    latency_first_byte_ms integer,
    duration_ms integer,
    error_code text,
    created_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz
);
CREATE INDEX llm_usage_user_created ON llm_usage (user_id, created_at DESC);
CREATE INDEX llm_usage_pending ON llm_usage (created_at) WHERE status = 'PENDING';
CREATE INDEX llm_usage_created ON llm_usage (created_at);   -- purge nocturne

CREATE TABLE llm_alert (
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    period_start timestamptz NOT NULL,
    threshold integer NOT NULL,
    sent_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, period_start, threshold)
);

CREATE TABLE llm_ops_alert (
    kind text NOT NULL CHECK (kind IN ('ADMIN_SPEND', 'ROUTE_DOWN', 'NO_ROUTE')),
    subject text NOT NULL,          -- palier ('2027-01:500'), id de route ou de fournisseur
    sent_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (kind, subject, sent_at)
);

-- ===== Accès au routeur (§9.5) =====

ALTER TABLE app_user DROP CONSTRAINT app_user_roles_known;
ALTER TABLE app_user ADD CONSTRAINT app_user_roles_known
    CHECK (roles <@ ARRAY['USER', 'ADMIN', 'CUSTOMER', 'FREEBIE', 'BACKUP_BETA', 'LLM_ROUTER']);

CREATE TABLE llm_access_grant (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    source text NOT NULL CHECK (source IN ('SUBSCRIPTION', 'ADMIN')),
    plan_id uuid NOT NULL REFERENCES llm_plan(id),
    subscription_id uuid,                       -- FK ajoutée après llm_subscription
    valid_from timestamptz NOT NULL DEFAULT now(),
    valid_until timestamptz,                    -- null = jusqu'à fin explicite
    ended_at timestamptz,
    granted_by uuid REFERENCES app_user(id),    -- ADMIN
    reason text,
    CHECK ((source = 'SUBSCRIPTION') = (subscription_id IS NOT NULL)),
    CHECK ((source = 'ADMIN') = (granted_by IS NOT NULL))
);
CREATE INDEX llm_access_grant_live ON llm_access_grant (user_id) WHERE ended_at IS NULL;

-- ===== Crédits achetés et paiement (§20) =====

CREATE TABLE llm_credit_pack (                  -- catalogue des recharges
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE,
    display_name text NOT NULL,
    price_ht_cents integer NOT NULL CHECK (price_ht_cents > 0),
    vat_rate_bp integer NOT NULL DEFAULT 2000,  -- 20 %
    credits_micro_eur bigint NOT NULL CHECK (credits_micro_eur > 0),
    validity_days integer NOT NULL DEFAULT 365 CHECK (validity_days > 0),
    allowed_plans text[] NOT NULL DEFAULT '{}',          -- codes d'offres ; vide = toutes
    external_price_ref text,
    sort_order integer NOT NULL DEFAULT 0,
    active boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE payment_customer (                 -- le compte chez le prestataire
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    external_id text NOT NULL,
    billing_synced_at timestamptz,              -- dernière copie de billing_profile chez le prestataire
    PRIMARY KEY (user_id, provider),
    UNIQUE (provider, external_id)
);

CREATE TABLE llm_purchase (                     -- un achat de recharge
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,   -- pièce comptable : pas de cascade
    pack_id uuid NOT NULL REFERENCES llm_credit_pack(id),
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    status text NOT NULL CHECK (status IN ('CREATED', 'PENDING_PAYMENT', 'PAID', 'FAILED', 'EXPIRED',
                                           'PARTIALLY_REFUNDED', 'REFUNDED', 'DISPUTED')),
    -- figés à la création (le prix du pack peut changer ensuite)
    price_ht_cents integer NOT NULL,
    vat_cents integer NOT NULL,
    total_cents integer NOT NULL,
    currency text NOT NULL DEFAULT 'EUR',
    credits_micro_eur bigint NOT NULL,
    validity_days integer NOT NULL,
    billing_snapshot jsonb NOT NULL,            -- raison sociale, adresse, SIREN, TVA au moment de l'achat
    -- prestataire
    external_checkout_id text UNIQUE,
    external_payment_id text UNIQUE,
    checkout_url_expires_at timestamptz,
    refunded_cents integer NOT NULL DEFAULT 0 CHECK (refunded_cents >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    paid_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (total_cents = price_ht_cents + vat_cents),
    CHECK (refunded_cents <= total_cents)
);
CREATE INDEX llm_purchase_user ON llm_purchase (user_id, created_at DESC);

CREATE TABLE llm_credit_lot (                   -- crédits du portefeuille, par origine
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    source text NOT NULL CHECK (source IN ('PURCHASE', 'ADMIN_GRANT', 'COMPENSATION')),
    purchase_id uuid UNIQUE REFERENCES llm_purchase(id),
    credits_micro_eur bigint NOT NULL CHECK (credits_micro_eur > 0),
    remaining_micro_eur bigint NOT NULL CHECK (remaining_micro_eur >= 0),
    frozen boolean NOT NULL DEFAULT false,      -- litige de paiement en cours
    expires_at timestamptz NOT NULL,
    created_by uuid REFERENCES app_user(id),    -- admin, pour ADMIN_GRANT / COMPENSATION
    reason text,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK ((source = 'PURCHASE') = (purchase_id IS NOT NULL)),
    CHECK (remaining_micro_eur <= credits_micro_eur)
);
CREATE INDEX llm_credit_lot_spendable ON llm_credit_lot (user_id, expires_at) WHERE remaining_micro_eur > 0;

CREATE TABLE llm_wallet (                       -- agrégat verrouillable des lots (cohérence vérifiée chaque nuit)
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    available_micro_eur bigint NOT NULL DEFAULT 0,   -- peut devenir négatif après un litige perdu
    reserved_micro_eur bigint NOT NULL DEFAULT 0 CHECK (reserved_micro_eur >= 0),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE llm_credit_movement (              -- grand livre, en ajout seul
    id bigserial PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    lot_id uuid REFERENCES llm_credit_lot(id),
    kind text NOT NULL CHECK (kind IN ('GRANT', 'CONSUME', 'EXPIRE', 'REFUND', 'DISPUTE_LOST', 'ADJUST')),
    amount_micro_eur bigint NOT NULL,           -- signé : + crédit, − débit
    usage_id uuid,                              -- CONSUME : la requête (pas de FK : le journal est purgé, §13)
    purchase_id uuid REFERENCES llm_purchase(id),
    actor_id uuid REFERENCES app_user(id),      -- admin, pour ADJUST / GRANT manuels
    reason text,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX llm_credit_movement_user ON llm_credit_movement (user_id, created_at DESC);

CREATE TABLE llm_subscription (                 -- abonnement payant à une offre (§20.9)
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE RESTRICT,
    plan_id uuid NOT NULL REFERENCES llm_plan(id),
    provider text NOT NULL CHECK (provider IN ('STRIPE', 'FAKE')),
    external_id text NOT NULL UNIQUE,
    status text NOT NULL CHECK (status IN ('INCOMPLETE', 'ACTIVE', 'PAST_DUE', 'CANCELED')),
    current_period_start timestamptz,
    current_period_end timestamptz,
    cancel_at_period_end boolean NOT NULL DEFAULT false,
    grace_until timestamptz,                    -- PAST_DUE : offre conservée jusqu'à cette date
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX llm_subscription_one_live ON llm_subscription (user_id) WHERE status <> 'CANCELED';

CREATE TABLE billing_seller (                   -- identité d'alex-app.fr sur les factures, versionnée
    id serial PRIMARY KEY,
    valid_from timestamptz NOT NULL UNIQUE,
    legal_name text NOT NULL,                   -- raison sociale
    legal_form text NOT NULL,                   -- forme juridique (SAS, EURL, EI…)
    share_capital text,                         -- capital social (sociétés)
    address text NOT NULL,
    siren text NOT NULL CHECK (siren ~ '^[0-9]{9}$'),
    siret text CHECK (siret IS NULL OR siret ~ '^[0-9]{14}$'),
    rcs text,                                   -- « RCS Paris 123 456 789 »
    vat_number text,
    vat_regime text NOT NULL CHECK (vat_regime IN ('STANDARD', 'FRANCHISE')),   -- FRANCHISE : art. 293 B du CGI
    vat_on_debits boolean NOT NULL DEFAULT false,   -- option pour le paiement de la TVA d'après les débits
    late_payment_terms text NOT NULL,           -- pénalités de retard + indemnité forfaitaire de 40 €
    contact_email text NOT NULL
);

ALTER TABLE llm_access_grant ADD FOREIGN KEY (subscription_id) REFERENCES llm_subscription(id);

CREATE TABLE invoice_sequence (                 -- numérotation continue, sans trou, par série et par année
    series text NOT NULL CHECK (series IN ('F', 'AV')),     -- F = facture, AV = avoir
    year integer NOT NULL,
    last_number integer NOT NULL DEFAULT 0,
    PRIMARY KEY (series, year)
);

CREATE TABLE llm_invoice (                      -- factures et avoirs émis par alex-app.fr (immuables)
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    number text NOT NULL UNIQUE,                -- F2027-000123 / AV2027-000004
    kind text NOT NULL CHECK (kind IN ('INVOICE', 'CREDIT_NOTE')),
    user_id uuid REFERENCES app_user(id) ON DELETE SET NULL,   -- l'identité est dans buyer_snapshot
    purchase_id uuid REFERENCES llm_purchase(id),
    subscription_id uuid REFERENCES llm_subscription(id),
    corrects_invoice_id uuid REFERENCES llm_invoice(id),      -- avoir : la facture corrigée
    seller_id integer NOT NULL REFERENCES billing_seller(id),
    buyer_snapshot jsonb NOT NULL,              -- raison sociale, adresse, SIREN, n° TVA figés
    lines jsonb NOT NULL,                       -- désignation, quantité, PU HT, taux TVA, montants
    operation_category text NOT NULL DEFAULT 'SERVICES',      -- mention obligatoire (réforme)
    total_ht_cents integer NOT NULL,
    total_vat_cents integer NOT NULL,
    total_ttc_cents integer NOT NULL,
    vat_mention text,                           -- « TVA non applicable, art. 293 B du CGI », autoliquidation…
    issued_at timestamptz NOT NULL,
    paid_at timestamptz,                        -- facture acquittée (paiement reçu avant émission)
    period_start timestamptz,                   -- abonnement : période facturée
    period_end timestamptz,
    pdf bytea NOT NULL,                         -- Factur-X (PDF/A-3 + XML CII), généré une fois
    pdf_sha256 bytea NOT NULL CHECK (octet_length(pdf_sha256) = 32),
    einvoice_status text NOT NULL DEFAULT 'NOT_REQUIRED'
        CHECK (einvoice_status IN ('NOT_REQUIRED', 'PENDING', 'SENT', 'ACCEPTED', 'REJECTED')),
    einvoice_ref text,                          -- identifiant chez la plateforme agréée
    CHECK (total_ttc_cents = total_ht_cents + total_vat_cents),
    CHECK ((kind = 'CREDIT_NOTE') = (corrects_invoice_id IS NOT NULL)),
    CHECK (num_nonnulls(purchase_id, subscription_id) = 1)
);
-- immuable : aucune mise à jour hors statut de transmission, aucune suppression (trigger)

CREATE TABLE payment_event (                    -- événements reçus du prestataire : idempotence et rejeu
    provider text NOT NULL,
    event_id text NOT NULL,
    type text NOT NULL,                         -- type du prestataire (checkout.session.completed…)
    normalized text,                            -- PAYMENT_SUCCEEDED, REFUNDED… (§20.7)
    received_at timestamptz NOT NULL DEFAULT now(),
    processed_at timestamptz,
    status text NOT NULL CHECK (status IN ('RECEIVED', 'PROCESSED', 'IGNORED', 'FAILED')),
    error text,
    payload jsonb NOT NULL,                     -- objet de l'événement (aucun numéro de carte : le prestataire ne les envoie pas)
    PRIMARY KEY (provider, event_id)
);

CREATE TABLE llm_auto_recharge (                -- prévu, pas en V1 (§20.10)
    user_id uuid PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    enabled boolean NOT NULL DEFAULT false,
    threshold_micro_eur bigint NOT NULL,
    pack_id uuid NOT NULL REFERENCES llm_credit_pack(id),
    max_per_month integer NOT NULL DEFAULT 2,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE llm_admin_event (
    id bigserial PRIMARY KEY,
    admin_id uuid NOT NULL REFERENCES app_user(id),
    target text NOT NULL,
    action text NOT NULL,
    detail jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
```

Changement d'une table existante (clé d'appareil, §19.3) : la contrainte `oauth_grant_resources` est recréée
avec `https://api.alex-app.fr/llm` en plus (`ALTER TABLE oauth_grant DROP CONSTRAINT … ADD CONSTRAINT …`), et la
ressource ajoutée à `alex.oauth.resources` / au client `alex-desktop` dans `application.yml`.

(RLS : à aligner sur `BackupRls` si l'on veut la même garantie pour `llm_usage*`, `llm_alert` et `llm_api_key`.)

---

## 15. Organisation du code

Paquet `fr.alex_app.api.llm` :

```
llm/
  LlmProperties              clé maître, délais, keep-alive, seuils admin, rétention
  auth/     LlmKeyFilter, ApiKeyService, ApiKeyRepository, LlmSecurityConfig (chaîne dédiée)
  config/   ProviderRepository, ModelRepository, PlanRepository, FxRateRepository,
            SecretBox (AES-GCM), UpstreamUrlGuard
  policy/   PolicyResolver (offre + surcharge + zone + raisonnement), ConcurrencyGate
  routing/  RoutePlanner (modèle par défaut, liste ordonnée des candidats, motifs d'exclusion),
            FailoverExecutor (essais successifs avant premier octet), RouteHealth (quarantaine en mémoire)
  pricing/  Pricing (coût d'achat, marge, facturé — BigDecimal, un arrondi)
  metering/ Reservations (tx 1 / tx 2), UsageRepository, PendingSweeper (@Scheduled)
  alerts/   LlmAlerts (seuils utilisateur), LlmOpsAlerts (dépense globale, route en quarantaine, aucune route)
  proxy/    ChatCompletionsController, ModelsController, UsageController,
            RequestSanitizer (liste blanche), UpstreamClient, SseRelay (+ keep-alive), OpenAiErrors
  admin/    ProviderAdminController, ModelAdminController, PlanAdminController, UserLlmAdminController,
            SupervisionAdminController, AdminTestController (tests §5.4), LlmAdminAudit
  account/  LlmAccountController
  credits/  Wallet (réservation / consommation sur lots), CreditLedger (mouvements, invariants), CreditExpiryJob,
            PeriodService (ouverture, renouvellement, offre effective)
  settings/ AppSettings (réglages typés, bornes, cache), SettingsAdminController
  invoicing/ InvoiceService (émission, numérotation, avoirs), FacturXRenderer, SellerRepository,
            EInvoicingPlatform (port, plus tard)
  payments/ PaymentProvider (port), FakeProvider, PaymentWebhookController, PaymentEventProcessor (machine à
            états, idempotence), PurchaseService, SubscriptionService, CustomerSync (file asynchrone),
            payments/stripe/ (story séparée)
```

## 16. Contrat OpenAPI / Swagger

`static/openapi.yaml` : nouveaux tags **« Model router (OpenAI-compatible) »**, **« Model router — admin »**,
**« Model router — account »** ; schéma de sécurité `llmApiKey` (http bearer) ; schémas `ChatCompletionRequest`,
`ChatCompletionResponse`, `ChatCompletionChunk`, `ModelList`, `Model` (avec les extensions `alex_*`),
`OpenAiError`, `LlmUsage`, `PricePreview`, et ceux de l'admin (`LlmProvider`, `LlmRoute`, `LlmPlan`,
`RouteHealth`, `ProviderTestResult`, `RouteTestResult`, `RoutingSimulation`). Recommandation `stream: true` pour les routes à raisonnement.
`SpecContractTests` étendu aux nouvelles routes.

## 17. Tests (règle `AGENT.md` : complexité cognitive > 5 ou regex)

- **Unitaires** : `Pricing` (recouvrements cached/reasoning, change, marge, facteur d'offre, plancher, arrondi
  unique au supérieur), `RequestSanitizer` (liste blanche,
  plafonds, `reasoning_effort` autorisé/refusé/absent), `SseRelay` (parsing `data:`, `[DONE]`, chunk `usage`,
  keep-alive pendant un silence), `UpstreamUrlGuard` (regex + IP privées), `SecretBox` (AAD, rotation),
  `PolicyResolver`, `RoutePlanner` (défaut par compte, ordre, exclusions : zone, offre, contexte,
  `failover_target`, quarantaine en fin de liste, `x-alex-failover: off`), `FailoverExecutor` (quels défauts
  basculent, lesquels non, plafond d'essais), `RouteHealth` (seuil, quarantaine doublée, essai à
  l'expiration), `LlmAlerts` (franchissement de seuil, une seule fois par mois, opt-out sauf 100 %), purge du journal (compte actif : 3 mois glissants ; compte inactif : historique figé puis supprimé 6 mois après la dernière activité ; retour à l'activité ; `PENDING` épargnées).
- **Intégration** (Testcontainers Postgres + faux fournisseur HTTP local) : clé valide/révoquée/expirée,
  `/models` filtré UE et prix marge incluse, budget épuisé → `429 insufficient_quota` + e-mail 100 % en outbox,
  franchissement 80 % → un seul e-mail, réservation concurrente au bord du budget, fournisseur silencieux 40 s →
  keep-alive reçus et réponse complète, déconnexion client en plein stream → `ESTIMATED`, bascule avant premier
  octet facturé au prix de la route servie, réservation au prix du candidat le plus cher, clé fournisseur
  refusée → fournisseur en quarantaine + e-mail admin, `model: "auto"` → défaut du compte, `PENDING` balayé, **aucun contenu de prompt en base ni dans les
  logs**.
- **Clés** : somme de contrôle (unitaire, regex), clé affichée une seule fois (aucune route ne la renvoie
  ensuite), clé d'appareil créée par jeton DPoP `alex-desktop` et refusée à `alex-assistant`, rotation (ancienne
  clé valable 24 h puis `ROTATED`), révocation de l'appareil → clé refusée, sous-budget de clé → `429
  insufficient_quota`, clé en paramètre d'URL → `400`, en-tête `Authorization` absent des logs capturés.
- **Crédits et paiement** (avec `FakeProvider`) : achat complet (checkout → événement signé → lot → réservation
  qui le voit), retour navigateur sans événement → aucun crédit, signature fausse → 400 et rien d'écrit,
  événement rejoué → sans effet, événements dans le désordre, montant différent → anomalie, paiement différé,
  expiration du checkout, remboursement partiel / total / au-delà du restant (refusé sans `force`), litige ouvert →
  lot gelé, perdu → portefeuille négatif et consommation bloquée, ordre de consommation (inclus puis lots par
  expiration), expiration nocturne, invariants du grand livre, abonnement (activation, renouvellement → nouvelle
  période, impayé → grâce puis fin du droit et retrait de `LLM_ROUTER`, changement d'offre), événement `livemode` incohérent
  ignoré, suppression d'un compte avec achats → anonymisation ; souscription refusée hors `CUSTOMER` /
  `FREEBIE`, recharge refusée sans `LLM_ROUTER` ; lot créé à 12 mois.
- **Rôle `LLM_ROUTER`** : posé à l'activation de l'abonnement ou à l'accès manuel, retiré à la fin du dernier
  droit (résiliation, fin de grâce, `valid_until`) ; **aucun appareil déconnecté** à son retrait (OCR et
  sauvegarde continuent) ; `PUT …/roles` avec `LLM_ROUTER` → 400 ; clés refusées (`403 llm_access_required`) sans
  le rôle puis acceptées à la réactivation ; portefeuille conservé ; compte sans droit (BYOK) : `/llm/v1/**` et
  `/desktop/v1/llm/*` → 403, aucune ligne créée.
- **Paramètres admin** : checkout refusé sans identité de vendeur ; nouvelle version du vendeur sans effet sur les
  factures déjà émises ; spécimen non numéroté (compteur inchangé) ; `app_setting` hors bornes → 400, valeur
  appliquée sans redémarrage ; une seule plateforme de facturation active ; identifiants jamais relus.
- **Factures** : facture acquittée émise à chaque paiement confirmé (recharge, échéance) et jamais sinon ;
  numérotation sans trou sous émissions concurrentes et après une transaction annulée ; avoir au remboursement
  rattaché à sa facture ; mentions présentes (vendeur versionné, acheteur figé, TVA selon le régime) ; XML
  Factur-X valide (validateur EN 16931) ; immuabilité (mise à jour / suppression refusées) ; PDF accessible au
  seul titulaire.
- **Clés des fournisseurs** : `PRIORITY` et `ROUND_ROBIN`, `401` → clé suivante + quarantaine longue + e-mail,
  `429` → clé suivante, `5xx` → pas de changement de clé mais bascule de route, toutes les clés en échec →
  bascule de route, `rpm_limit` respecté, dernière clé active non supprimable.
- **Information du client** : aucune réponse client (`/models`, `/usage`, en-têtes, erreurs, `/account/llm/*`) ne
  contient prix d'achat, marge, taux de change, identifiant de clé fournisseur ou identifiant de requête chez le
  fournisseur.
- **API d'admin** (intégration, une classe par contrôleur) :
  - **sécurité** de chaque route : anonyme → 401, compte sans rôle `ADMIN` → 403, sans jeton CSRF → 403 ;
  - **validation** : `base_url` non https ou IP privée → 400, marge < ×1,00 → 400, priorités incomplètes ou en
    double → 400, suppression d'un fournisseur ou d'une route utilisés → 409 ;
  - **secrets** : la clé fournisseur n'apparaît dans **aucune** réponse ni dans `llm_admin_event` ;
  - **audit** : chaque écriture produit exactement un `llm_admin_event` ;
  - **tests admin** contre le faux fournisseur : `providers/{id}/test` (succès, clé refusée, modèle manquant),
    `models/{id}/test` (stream et non-stream, `usage` et coût renvoyés, **réponse absente de la base**, pas de
    débit, ligne `ADMIN_TEST`), `test-all`, `routing/simulate` (ordre et motifs d'exclusion), `alerts/test`
    (e-mail en outbox) ;
  - `PUT models/priorities` : réordonnancement atomique, `/models` d'un client reflète le nouvel ordre et le
    nouveau défaut.

## 18. Lots

1. **Socle de configuration** : V2 (providers, **clés multiples des fournisseurs**, routes, fx, plans, admin_event), `SecretBox`, `UpstreamUrlGuard`,
   `Pricing`, API admin fournisseurs / routes / offres / change (avec priorités et `price-preview`), audit,
   `providers/{id}/test`.
2. **Accès et clés API** : rôle `LLM_ROUTER`, `llm_access_grant`, `LlmAccess.sync` (sans révocation des
   appareils), accès manuel admin ; `llm_api_key` (personnelles et d'appareil, format avec somme de contrôle, sous-budget),
   routes `/account/llm/keys`, `LlmKeyFilter`, chaîne de sécurité dédiée, ressource OAuth
   `https://api.alex-app.fr/llm` + routes `/desktop/v1/llm/*`, révocation avec l'appareil, e-mail
   `LLM_KEY_CREATED`.
3. **Routeur** : `/llm/v1/models`, `/llm/v1/chat/completions` (non-stream puis stream + keep-alive),
   sanitizer, raisonnement, erreurs OpenAI, zone UE, `spring.mvc.async.request-timeout`, **modèle par défaut
   et bascule** (`RoutePlanner`, `FailoverExecutor`, `RouteHealth`), `models/{id}/test`, `test-all`,
   `routing/simulate`, `health`.
4. **Comptage, plafonds et alertes** : réservation/régularisation, `llm_usage*`, débit, streams,
   `PendingSweeper`, `/llm/v1/usage`, `/account/llm/usage`, alertes utilisateur et admins (modèles d'e-mails
   fr/en, `alerts/test`), supervision admin (usage, CSV, comptes, clés, alertes, événements).
5. **Crédits, paiement et factures (sans prestataire réel)** : périodes, portefeuille, lots, grand livre,
   catalogue, achats, abonnements, `PaymentProvider` + `FakeProvider`, webhook, **factures et avoirs Factur-X**
   (vendeur, numérotation, immuabilité), e-mails, API client et admin de §21, tâches (expiration, invariants),
   anonymisation à la suppression de compte.
6. **Exploitation** : `deploy/caddy/www.caddy` et `frontend/Caddyfile` (§11.2), `stop_grace_period`,
   `DEPLOY.md` (Caddy, nginx de référence, variables `ALEX_LLM_*`), rétention, OpenAPI complet.
7. **Adaptateur Stripe** (story séparée, **livrée avec la V1**) : envoi des factures et reçus Stripe désactivé, `StripeProvider`, configuration du compte Stripe (produits, prix,
   point d'événements, factures, portail client), tests en mode test Stripe.
8. *(Avant le 1er septembre 2027)* transmission des factures à une plateforme agréée.
9. *(Plus tard)* recharge automatique, adaptateur Anthropic, jetons OAuth `llm`, tarifs par paliers de contexte, facturation.

À la fin du lot 3, le contrat client est figé : la story du plugin Obsidian peut démarrer. Le lot 6 doit être
déployé **avant** d'ouvrir les routes à raisonnement en production.

## 19. Intégration au plugin Obsidian et sécurité des clés

### 19.1 Comment le plugin accède aujourd'hui à OCR et MCP (dépôt `e-actes-obsidian-plugin`)

| Service | Qui appelle | Authentification | Où est le secret |
|---|---|---|---|
| OCR, sauvegarde, compte | le **plugin** lui-même (`src/auth/`) | OAuth PKCE (navigateur, retour `127.0.0.1`), client `alex-desktop`, jetons **DPoP** de 5 min, une audience par service (`RESOURCES` de `src/auth/config.ts`) | clé DPoP **non exportable** dans IndexedDB ; jeton de rafraîchissement dans `app.secretStorage` (trousseau du système) ; jetons d'accès en mémoire |
| MCP (outils juridiques) | les **agents** (Claude Code, OpenCode) lancés par Copilot | OAuth PKCE propre à l'agent, client `alex-assistant`, jetons **Bearer** (les agents ne savent pas signer une preuve DPoP par requête), ressource mcp seulement | gardés par l'agent, **hors du coffre** (`claude mcp login`, `opencode mcp auth`) |
| Modèle (aujourd'hui) | **Copilot** (fournisseur « OpenAI Format » / Mistral) et l'agent **OpenCode** | clé API Mistral du cabinet, collée à la main | trousseau d'Obsidian, via Copilot |

Le routeur se substitue à la dernière ligne : Copilot / OpenCode pointent vers
`https://api.alex-app.fr/llm/v1` avec une clé `alx_…` au lieu de la clé Mistral.

Contraintes qui en découlent :
- **Clé statique obligatoire** : un fournisseur « OpenAI Format » de Copilot ou d'OpenCode n'accepte qu'une clé
  API en `Bearer` — ni OAuth, ni DPoP. C'est la raison d'être des clés `alx_`.
- **Claude Code n'est pas concerné** : il parle l'API Anthropic (Messages), pas Chat Completions. Le routeur sert
  Copilot (chat) et OpenCode (agent). Un adaptateur Anthropic est hors V1 (§2).

### 19.2 Options étudiées

| Option | Principe | Pour | Contre | Verdict |
|---|---|---|---|---|
| A. Clé personnelle collée à la main | créée sur le site, affichée une fois, collée dans Copilot | aucun code plugin, marche pour tout client | copier-coller (presse-papiers, capture d'écran), clé longue durée, pas liée à l'appareil, oubliée lors d'une déconnexion | **conservée** pour les clients tiers |
| B. **Clé d'appareil fournie par le plugin** | le plugin, déjà connecté en DPoP, demande une clé pour **son** appareil et la range lui-même | jamais affichée, jamais copiée ; révoquée avec l'appareil ; rotation automatique ; aucune nouvelle connexion | une clé statique existe toujours côté poste | **retenue** (défaut) |
| C. Proxy local dans le plugin | Copilot pointe sur `127.0.0.1`, le plugin relaie avec un jeton DPoP | aucun secret durable | relais SSE dans Obsidian, port local exposé aux autres processus (secret local nécessaire de toute façon), écarté pour MCP pour les mêmes raisons (PLAN-auth.md) | écartée en V1 |
| D. OAuth comme pour MCP | l'agent se connecte lui-même | standard | non supporté par les fournisseurs OpenAI de Copilot / OpenCode | impossible |

### 19.3 Option B : clé d'appareil (côté serveur)

**Nouvelle ressource OAuth** `https://api.alex-app.fr/llm`, scope `llm:keys`, rôle `LLM_ROUTER` (§9.5) :
ajoutée aux `resources` du client `alex-desktop` (pas à `alex-assistant` : un agent ne doit pas pouvoir se
fabriquer des clés) et à `oauth_grant_resources`. Les appareils déjà connectés passent par l'état
« consentement nécessaire » existant (comme la sauvegarde) : une nouvelle autorisation, une fois.

Routes de l'appareil (`/desktop/v1/llm/*`, jeton DPoP, audience `https://api.alex-app.fr/llm`) :

```
GET    /desktop/v1/llm/config     {baseUrl, defaultModel, models: [...]}  — ce que le plugin écrit dans Copilot
GET    /desktop/v1/llm/key        état de la clé de CET appareil : {exists, prefix, expiresAt, rotateAfter}
POST   /desktop/v1/llm/key        crée ou fait tourner la clé de CET appareil → {key, prefix, expiresAt}
DELETE /desktop/v1/llm/key        révoque la clé de CET appareil
```

- **Une clé active par appareil** (`grant_id` = l'appareil du jeton). `POST` alors qu'une clé existe = **rotation** :
  nouvelle clé, l'ancienne reste valable **24 h** (`replaces_id`, puis `ROTATED`) pour ne pas couper une
  conversation en cours.
- Réponse `Cache-Control: no-store`, clé **dans le corps uniquement**, jamais dans un en-tête ni une URL.
- Rotation recommandée par le serveur (`rotateAfter` = expiration − 14 j) ; le plugin la fait au démarrage.
- **Révocation de l'appareil → clé révoquée dans la même transaction** : branchement sur
  `GrantRepository.Revoked` (déjà utilisé par la sauvegarde), motif `DEVICE_REVOKED`. Couvre la déconnexion du
  plugin, la révocation depuis « Mes appareils », le changement de mot de passe, la réutilisation d'un jeton de
  rafraîchissement.
- Création limitée : 5 `POST` par heure et par appareil (`RateLimiter`).

### 19.4 Option B : ce que fera le plugin (story suivante, pour mémoire)

- Bouton « Activer l'assistant alex-app.fr » : `POST /desktop/v1/llm/key`, puis configuration de Copilot
  (fournisseur « OpenAI Format », `baseUrl`, clé, modèle par défaut `auto`, activé pour OpenCode) — le plugin sait
  déjà modifier les réglages de Copilot (`src/copilot.ts` : déchargement, écriture, rechargement).
- **Rangement de la clé** : dans le **trousseau d'Obsidian** comme Copilot le fait pour ses clés (« gardée par
  Copilot dans le trousseau d'Obsidian, pas dans le coffre », GUIDE_UTILISATEUR.md). Mécanisme exact à vérifier
  dans Copilot ; si le plugin ne peut pas l'y écrire lui-même, repli : fenêtre affichant la clé **une seule
  fois** avec un bouton « Copier » (presse-papiers vidé après 60 s) et les étapes à suivre dans Copilot.
- Rotation au démarrage si `rotateAfter` est passé ; `DELETE` à la déconnexion (la révocation de l'appareil le
  fait de toute façon côté serveur).
- Jamais : dans `data.json` du plugin, dans `.opencode/opencode.json`, dans une note, dans un fichier du coffre.

### 19.5 Sécurité : menaces et parades

| Menace | Parade |
|---|---|
| **Clé dans un fichier du coffre** (synchronisé, sauvegardé, partagé, versionné) | Jamais de clé dans le coffre (trousseau uniquement) ; le plugin vérifie à l'activation qu'aucune `alx_` n'apparaît dans `.opencode/opencode.json` ni dans `data.json` et alerte sinon. |
| **L'agent lit sa propre clé** (injection de prompt dans une pièce du dossier → l'agent lit la configuration et l'exfiltre) | Clé hors des fichiers lisibles par l'agent (`.obsidian` déjà refusé en lecture à OpenCode) ; surtout, **rayon d'action réduit** : la clé ne donne accès **qu'au routeur** (pas au compte, ni à la sauvegarde, ni à MCP), sous budget plafonné, alerté, révocable en un clic. Le pire cas est une consommation de crédits, bornée. |
| **Clé copiée / affichée** | Clé d'appareil jamais affichée ; clé personnelle affichée **une seule fois**, jamais relisible (seul le hachage est gardé). |
| **Clé fuitée sur Internet** (dépôt, capture, ticket) | Préfixe `alx_` + somme de contrôle : détectable par les scanners de secrets ; e-mail à la création ; « dernier usage » visible ; révocation immédiate. |
| **Clé volée sur le poste** | Clé d'appareil révoquée avec l'appareil ; expiration 90 j et rotation ; sous-budget par clé ; alertes de consommation. |
| **Usage depuis un autre poste** | V1 : visible dans « dernier usage » (date) ; ultérieur : alerte « nouvelle origine » (pays déduit de l'IP, IP non stockée). |
| **Fuite par les logs** | `Authorization` jamais journalisé par l'API ; Caddy masque `Authorization` dans ses logs par défaut (ne pas activer `log_credentials`) ; clé refusée si passée en paramètre d'URL (`400`, jamais en `?api_key=`) ; aucune erreur ne recopie la clé. |
| **Fuite de la base** | Hachages SHA-256 de 256 bits d'entropie : inexploitables ; les clés des fournisseurs sont chiffrées (§5.3). |
| **Force brute / énumération** | 256 bits ; somme de contrôle rejetée sans requête en base ; `401` limités par IP (`RateLimiter`). |
| **Appel depuis une page web** (CORS) | Pas de CORS sur `/llm/v1/**` par défaut ; si Copilot appelle depuis le moteur de rendu (à vérifier : `requestUrl` d'Obsidian contourne CORS), n'autoriser que l'origine `app://obsidian.md`. |
| **Un agent qui se fabrique des clés** | `llm:keys` réservé au client `alex-desktop` (DPoP, clé non exportable) ; jamais à `alex-assistant`. |

### 19.6 Contrat pour le plugin (story suivante)

- Base URL `https://api.alex-app.fr/llm/v1`, `Authorization: Bearer alx_…` (clé d'appareil de §19.3, ou clé
  personnelle créée sur le site).
- `GET /desktop/v1/llm/config` pour configurer Copilot sans rien coder en dur.
- Modèle : présélectionner `auto` (le modèle par défaut, `alex_default`) ; laisser choisir une route précise.
- Raisonnement : proposer `alex_reasoning.allowed`, présélectionner `alex_reasoning.recommended`.
- Afficher la route servie (`x-alex-route`) quand une bascule a eu lieu (`x-alex-failover-from`).
- Toujours `stream: true` ; ignorer les commentaires SSE (`: keep-alive`).
- Jauge via `/usage` ; message dédié sur `429 insufficient_quota`.

## 20. Crédits, renouvellement et paiement (prêt pour Stripe ou un autre prestataire)

Cette conception ne branche **aucun** prestataire de paiement : elle prévoit tout ce dont Stripe (ou un autre)
aura besoin, pour que le branchement soit un **adaptateur** et non une refonte. Règle de fond : **le serveur ne
crédite qu'à la réception d'un événement de paiement vérifié**, jamais sur la foi d'un retour du navigateur.

### 20.1 Deux sortes de crédits

| | Crédits **inclus** (offre) | Crédits **achetés / offerts** (portefeuille) |
|---|---|---|
| Origine | l'offre du droit d'accès (abonnement IA ou accès accordé par l'admin, §9.5) | recharge achetée, geste commercial, compensation |
| Durée | la **période** ; perdus à son terme | **lot daté** (12 mois par défaut pour un achat) |
| Renouvellement | automatique à chaque période (§20.2) | non : nouvel achat |
| Stockage | `llm_usage_period.allowance_*` | `llm_credit_lot`, `llm_wallet`, `llm_credit_movement` |

Ordre de consommation : **crédits inclus d'abord**, puis les lots par date d'expiration croissante. Tous les
montants sont **hors taxes**.

### 20.2 Périodes et renouvellement

- Sans abonnement : période = mois calendaire (`source = CALENDAR`), créée paresseusement à la première requête.
- Avec abonnement : période = période de facturation de l'abonnement (`source = SUBSCRIPTION`), ouverte par
  l'événement de **renouvellement payé** (§20.7). Pas d'ouverture sans paiement confirmé.
- À l'ouverture, `allowance_micro_eur` est **figé** depuis l'offre en vigueur (un changement d'offre ne réécrit
  pas une période ouverte, sauf changement d'abonnement : §20.9).
- Pas de report des crédits inclus non consommés (`carry_over` possible plus tard).

### 20.3 Portefeuille et grand livre

- **Lot** (`llm_credit_lot`) : crédits d'une origine, restant, date d'expiration (**12 mois** après l'achat pour une
  recharge), gel éventuel (litige).
- **Grand livre** (`llm_credit_movement`, **en ajout seul**, jamais modifié) : `GRANT`, `CONSUME`, `EXPIRE`,
  `REFUND`, `DISPUTE_LOST`, `ADJUST`. Chaque mouvement est signé, daté, rattaché à un lot, à une requête, à un achat
  ou à un admin.
- **Portefeuille** (`llm_wallet`) : agrégat verrouillé par les réservations (§8.3), pour ne pas sommer les lots à
  chaque requête.
- **Invariants vérifiés chaque nuit** : Σ mouvements = Σ restants des lots = `available` du portefeuille ;
  restant ≥ 0. Écart → e-mail `LLM_ADMIN_LEDGER_MISMATCH`, rien n'est corrigé automatiquement.
- **Expiration** : tâche quotidienne, lots échus → `EXPIRE` du restant ; e-mail `LLM_CREDITS_EXPIRING` 30 jours
  avant.
- Les lots gelés ne sont pas consommables.

### 20.4 Catalogue

- **Recharges** (`llm_credit_pack`) : prix HT, taux de TVA, crédits apportés, validité, offres autorisées,
  **référence du prix chez le prestataire** (`external_price_ref`), actif. Les crédits apportés peuvent dépasser
  le prix (bonus de volume).
- **Offres vendables** (`llm_plan.purchasable`) : prix HT, intervalle (mois / an), référence du prix chez le
  prestataire (§20.9).
- Le catalogue est servi par l'API (`GET /account/llm/packs`, `GET /account/llm/plans`) : le site n'a aucun prix en
  dur.

### 20.5 Achat d'une recharge : cycle de vie

```
CREATED ──checkout ouvert──► PENDING_PAYMENT ──paiement confirmé──► PAID ──remboursement partiel──► PARTIALLY_REFUNDED
   │                              │  │                                │ └──remboursement total──► REFUNDED
   │                              │  └──échec (ex. SEPA refusé)──► FAILED
   │                              └──abandon (24 h)──► EXPIRED       └──litige──► DISPUTED ──gagné──► PAID
   └──(jamais d'état sauté ; un événement qui ferait reculer l'état est ignoré et tracé)    └──perdu──► REFUNDED
```

1. `POST /account/llm/checkout {packId}` : contrôles (rôle `LLM_ROUTER`, recharge autorisée pour l'offre du compte, **profil de facturation complet** — achat
   B2B, la facture doit porter raison sociale, adresse, SIREN, n° de TVA —, pas plus de 5 achats en attente,
   `RateLimiter`), création de `llm_purchase` avec prix, TVA, crédits et **copie du profil de facturation
   figés**, puis demande au prestataire d'une page de paiement → `{purchaseId, checkoutUrl}`.
2. Le navigateur paie chez le prestataire, puis revient sur `/compte/credits?achat=<id>` : la page **interroge**
   `GET /account/llm/purchases/{id}` jusqu'à `PAID` (ou « paiement en cours de confirmation »).
3. Événement `PAYMENT_SUCCEEDED` : vérification **montant et devise = achat**, passage `PAID`, création du lot
   (`GRANT`), **émission de la facture acquittée** (§20.12), e-mail `LLM_CREDITS_ADDED` avec la facture, le tout
   dans **une** transaction. Montant différent → achat laissé en
   attente + `LLM_ADMIN_PAYMENT_ANOMALY`.

Les crédits sont utilisables dès la confirmation : la réservation suivante les voit.

### 20.6 Remboursements et litiges

- **Remboursement** : admin uniquement en V1 (achat entre professionnels : pas de droit de rétractation ; règles
  dans les CGV). `POST /admin/llm/purchases/{id}/refund {amountCents?, reason}` → demande au prestataire ; à la
  **confirmation** (`REFUNDED`), mouvement `REFUND` sur le lot, au plus du **restant** non consommé (au-delà :
  `force: true` explicite, le portefeuille peut alors devenir négatif).
- **Litige** (contestation bancaire) : `DISPUTE_OPENED` → lot **gelé**, achat `DISPUTED`, e-mail admin ;
  `DISPUTE_WON` → dégel ; `DISPUTE_LOST` → `DISPUTE_LOST` du restant et, si les crédits ont déjà été consommés,
  portefeuille négatif : la consommation est bloquée tant qu'il n'est pas positif.
- **Avoirs** : à chaque remboursement confirmé (et à un litige perdu), **avoir** émis automatiquement par
  alex-app.fr (série `AV`), rattaché à la facture d'origine, pour le montant remboursé.

### 20.7 Interface avec le prestataire (port / adaptateur)

**Sortant** — interface `PaymentProvider`, une implémentation par prestataire (`StripeProvider` plus tard,
`FakeProvider` dès la V1) :

| Opération | Usage |
|---|---|
| `upsertCustomer(user, billingProfile)` | crée / met à jour le client chez le prestataire (appelé à chaque modification de `billing_profile`) |
| `createCheckout(purchase)` | page de paiement d'une recharge (clé d'idempotence = `purchase.id`, métadonnées `purchase_id`, `user_id`) |
| `createSubscriptionCheckout(user, plan)` | page de souscription à une offre |
| `createPortalSession(user)` | page du prestataire : moyens de paiement, factures, résiliation |
| `refund(purchase, amountCents)` | remboursement |
| `cancelSubscription(subscription, atPeriodEnd)` | résiliation (admin) |
| `fetchEvent(eventId)` | relecture d'un événement chez le prestataire (rejeu admin) |
| `healthCheck()` | clé valide, point d'événements déclaré et abonné aux bons types (test admin) |

**Entrant** — `POST /payments/webhook/{provider}` (public, hors CSRF, hors session) :
- corps **brut** conservé pour la **vérification de signature** par l'adaptateur (secret du point d'événements,
  tolérance 5 min) ; signature absente ou fausse → `400`, rien n'est écrit ;
- **idempotence** : `payment_event (provider, event_id)` unique — un événement déjà traité est acquitté sans
  effet ;
- l'adaptateur **traduit** en événements normalisés, seuls connus du reste du code :

| Normalisé | Effet |
|---|---|
| `CHECKOUT_COMPLETED` (paiement différé, ex. SEPA) | achat reste `PENDING_PAYMENT` |
| `PAYMENT_SUCCEEDED` | §20.5 étape 3 |
| `PAYMENT_FAILED` | `FAILED`, e-mail `LLM_PAYMENT_FAILED` |
| `CHECKOUT_EXPIRED` | `EXPIRED` |
| `REFUNDED (montant cumulé)` | §20.6 |
| `DISPUTE_OPENED` / `DISPUTE_WON` / `DISPUTE_LOST` | §20.6 |
| `SUBSCRIPTION_ACTIVATED` / `RENEWED (période)` / `PAST_DUE` / `CANCELED` | §20.9 |
| (factures du prestataire) | ignorées : seules les factures d'alex-app.fr font foi (§20.12) |
| `CUSTOMER_UPDATED` | ignoré (la source de vérité du profil est alex-app.fr) |

- **ordre non garanti** : la machine à états ignore un recul et l'enregistre (`IGNORED`) ; un événement pour un
  achat inconnu est conservé (`FAILED`) et signalé ;
- traitement **dans la transaction** de l'enregistrement, réponse `2xx` après validation ; en cas d'erreur `5xx`
  (le prestataire réessaie) ;
- `FakeProvider` : une page locale « Payer / Refuser / Abandonner » qui émet les mêmes événements signés → tout le
  circuit (achat, crédit, remboursement, litige, abonnement) est **testable sans Stripe**, en intégration et en
  local.

**Configuration** (environnement) : `ALEX_PAYMENT_PROVIDER` (`fake` / `stripe` / `disabled`, défaut `disabled`),
`ALEX_PAYMENT_SECRET_KEY` (clé à **droits restreints** : clients, paiements, remboursements, abonnements, rien
d'autre), `ALEX_PAYMENT_WEBHOOK_SECRET`, `ALEX_PAYMENT_MODE` (`test` / `live`, vérifié contre le champ `livemode`
des événements : un événement de test n'est jamais traité en production).

### 20.8 Identité de facturation

- La source est `billing_profile` (existant : raison sociale, adresse, SIREN, SIRET, n° de TVA, normalisés par
  `BillingRules`) ; à chaque modification, `upsertCustomer` (tâche asynchrone via une file, comme l'`Outbox`, pour
  ne pas bloquer la saisie si le prestataire est indisponible).
- Chaque achat **fige** une copie (`billing_snapshot`) : la facture reflète l'identité au moment de l'achat.
- Pas de données de carte chez alex-app.fr (pages hébergées par le prestataire : hors périmètre PCI-DSS au-delà du
  questionnaire le plus simple).

### 20.9 Abonnement payant à une offre (V1)

- Réservé aux rôles `CUSTOMER` et `FREEBIE` ; la souscription crée le droit `SUBSCRIPTION` et donc le rôle
  `LLM_ROUTER` (§9.5). Une offre `purchasable` se souscrit par `POST /account/llm/subscription/checkout {planCode}` → page du
  prestataire.
- **Offre effective** d'un compte : abonnement `ACTIVE` (ou `PAST_DUE` dans sa période de grâce) > accès manuel
  de l'admin ; la surcharge admin (§9.2) s'applique par-dessus.
- `RENEWED` (paiement de l'échéance confirmé) → nouvelle période (§20.2) aux dates du prestataire **et facture
  acquittée** de la période. `PAST_DUE` → grâce 7 jours
  (`grace_until`), e-mail ; au-delà, fin du droit (`LLM_ROUTER` retiré s'il n'y a pas d'autre droit).
  `CANCELED` → fin du droit à la date de fin de période.
- Changement d'offre en cours de période : nouvelle période ouverte immédiatement avec les crédits inclus de la
  nouvelle offre ; la consommation déjà faite est conservée sur l'ancienne (la proration financière est faite par
  le prestataire).
- Gestion (carte, résiliation, factures) : `POST /account/billing/portal` → page du prestataire.

### 20.10 Recharge automatique (prévue, pas en V1)

Table `llm_auto_recharge` (seuil, recharge, maximum par mois). Nécessite un moyen de paiement enregistré et le
paiement « hors session » du prestataire (authentification forte possible → échec + e-mail). Branchement : tâche
déclenchée en Tx 2 quand le portefeuille passe sous le seuil.

### 20.11 E-mails ajoutés

Client : `LLM_CREDITS_ADDED`, `LLM_PAYMENT_FAILED`, `LLM_CREDITS_EXPIRING`, `LLM_REFUND_ISSUED`,
`LLM_SUBSCRIPTION_RENEWED`, `LLM_SUBSCRIPTION_PAST_DUE`, `LLM_SUBSCRIPTION_ENDED`, `LLM_INVOICE_ISSUED` (facture
ou avoir, lien de téléchargement depuis `/compte`, jamais en pièce jointe d'un lien public). Les e-mails de reçu et
de facture du prestataire sont **désactivés**.
Admins : `LLM_ADMIN_PAYMENT_ANOMALY` (montant différent, achat inconnu, événement en échec),
`LLM_ADMIN_DISPUTE`, `LLM_ADMIN_LEDGER_MISMATCH`.

### 20.12 Factures émises par alex-app.fr, comptabilité, obligations

Le prestataire de paiement **encaisse** ; alex-app.fr **facture**. Les documents que le prestataire produit
lui-même (ex. objets « invoice » des abonnements Stripe) ne sont ni envoyés au client ni montrés dans son espace
(envoi désactivé, historique masqué dans le portail) : une seule facture par vente.

**Quand**
- Recharge : facture **acquittée** à la confirmation du paiement (`PAYMENT_SUCCEEDED`), même transaction que le
  crédit.
- Abonnement : facture acquittée à chaque échéance payée (`SUBSCRIPTION_ACTIVATED`, `RENEWED`), avec la période
  facturée.
- Remboursement ou litige perdu : **avoir** sur la facture d'origine.
- Jamais de facture pour un paiement échoué ou en attente.

**Numérotation** : continue, chronologique, **sans trou**, par série et par année (`F2027-000123`,
`AV2027-000004`). Compteur `invoice_sequence` verrouillé (`FOR UPDATE`) dans la transaction qui émet : pas de
séquence PostgreSQL (elle laisse des trous en cas d'annulation).

**Contenu** (mentions obligatoires entre professionnels) : numéro, date d'émission ; **vendeur** (raison sociale,
forme, capital, adresse, SIREN, RCS, n° de TVA — table `billing_seller`, versionnée) ; **acheteur** (raison
sociale, adresse, **SIREN**, n° de TVA — copie figée de `billing_profile`) ; désignation (« Crédits IA — recharge
50 € », « Abonnement Cabinet — janvier 2027 »), quantité, prix unitaire HT, taux et montant de TVA, totaux HT /
TVA / TTC ; date de paiement (acquittée) ; catégorie d'opération (prestation de services) ; option TVA sur les
débits le cas échéant ; pénalités de retard et indemnité forfaitaire de 40 € ; mention de TVA selon le régime
(franchise en base : « TVA non applicable, art. 293 B du CGI » ; acheteur dans un autre État de l'UE avec n° de
TVA : autoliquidation). Le détail par tokens n'apparaît **pas** (le client achète des crédits, pas des tokens).

**Format** : **Factur-X** (PDF/A-3 avec le XML CII embarqué, profil EN 16931), généré **une fois** à l'émission,
stocké en base (`pdf` + empreinte SHA-256, sauvegardé avec la base) ; la facture est **immuable** (trigger : aucune
modification hors statut de transmission, aucune suppression). Bibliothèque envisagée : Mustangproject
(Apache 2.0, Java, s'appuie sur PDFBox) — nouvelle dépendance à valider ; validation du XML en test.

**Facturation électronique** : émission via une **plateforme agréée** obligatoire pour les PME et micro-entreprises
au **1er septembre 2027** (réception obligatoire depuis le 1er septembre 2026), et transmission des données de
paiement (prestations de services). Port `EInvoicingPlatform` (`submit(invoice)`, `status(ref)`, réception des
statuts) sur le modèle de `PaymentProvider`, plateforme et identifiants configurés par l'admin (§20.14) ; d'ici là `einvoice_status = NOT_REQUIRED`. Le format Factur-X et les
données figées rendent la transmission possible sans reprise.

**Comptabilité** : crédits vendus non consommés = produits constatés d'avance ; rapport admin du **passif de
crédits** (vendus, consommés, expirés, remboursés, restants) par mois ; export des factures et avoirs (CSV + PDF)
par période pour l'expert-comptable.

**Conservation** : factures, avoirs, achats et mouvements liés sont des pièces comptables (10 ans) :
`ON DELETE RESTRICT` / `SET NULL` ; à la suppression d'un compte, l'utilisateur est **anonymisé** pour ces lignes
(les factures gardent leur copie figée de l'acheteur, comme la loi l'exige) — procédure à ajouter à la suppression
de compte existante.

**RGPD** : le prestataire de paiement est un sous-traitant (registre, CGV).

### 20.14 Paramètres métier configurés par l'admin

Tout ce qui relève du **métier** se règle en base par l'API admin, sans redéploiement ; seuls les **secrets
d'infrastructure** et les réglages lus au démarrage restent dans l'environnement (`ALEX_LLM_MASTER_KEY`, URL de
base de données, `spring.mvc.async.request-timeout`, délais du serveur).

| Paramètre | Où | API admin | Règles |
|---|---|---|---|
| **Identité de facturation** d'alex-app.fr (raison sociale, forme, capital, adresse, SIREN, SIRET, RCS, n° TVA, régime de TVA, TVA sur les débits, conditions de retard, contact) | `billing_seller`, **versionnée** | `GET /admin/billing/seller` (version en vigueur + historique), `POST /admin/billing/seller` (nouvelle version datée), `POST /admin/billing/seller/preview` (facture d'exemple Factur-X, non numérotée, filigrane « SPÉCIMEN ») | contrôles SIREN / SIRET / TVA par `BillingRules` ; une version utilisée par une facture n'est jamais modifiée ; **aucun achat ni abonnement possible tant qu'aucune identité n'est saisie** (`503 billing_not_configured` sur le checkout) ; régime `FRANCHISE` → TVA 0 et mention art. 293 B, `STANDARD` → taux des recharges / offres |
| **Prix des recharges** | `llm_credit_pack` | `GET`, `POST /admin/llm/packs`, `PATCH /admin/llm/packs/{id}` | un achat en cours garde son prix figé ; le prix chez le prestataire (`external_price_ref`) est vérifié par `POST /admin/llm/packs/{id}/check` (montant et devise identiques) avant activation |
| **Prix des abonnements** et crédits inclus | `llm_plan` | `PATCH /admin/llm/plans/{id}` | un changement de prix d'abonnement crée une **nouvelle** référence de prix chez le prestataire (les prix y sont immuables) ; les abonnés existants gardent l'ancien jusqu'à migration explicite (`POST /admin/llm/plans/{id}/migrate-subscribers {effective: NEXT_PERIOD}`, e-mail d'information préalable) ; crédits inclus : appliqués à la période suivante |
| **Prix d'achat et marges des routes** | `llm_model`, `llm_fx_rate` | §5.4 | non rétroactif (figé dans `llm_usage`) |
| **Plateforme de facturation électronique** | `einvoicing_platform` | `GET`, `POST /admin/billing/einvoicing`, `PATCH /admin/billing/einvoicing/{id}`, `PUT …/{id}/credentials` (écriture seule, chiffrée comme les clés fournisseurs), `POST …/{id}/test` (authentification, annuaire : le SIREN d'alex-app.fr est-il inscrit ?), `POST …/{id}/activate` | une seule plateforme active ; mode `test` / `live` ; sans plateforme active, `einvoice_status = NOT_REQUIRED` et rappel admin à partir du 1er juin 2027 |
| **Limites des offres** (budget, débit, streams, taille, UE, seuils d'alerte) | `llm_plan` | §5.4 | appliquées à la requête suivante (budget : à la période suivante) |
| **Limites d'un compte** | `llm_user_limit` | §5.4 | immédiates |
| **Limites des clés des fournisseurs** (`rpm_limit`, stratégie) | `llm_provider_key`, `llm_provider` | §5.4 | immédiates |
| **Réglages d'exploitation** | `app_setting` | `GET /admin/settings`, `PATCH /admin/settings` | voir ci-dessous |

**`app_setting`** — réglages typés (clé, valeur JSON, type, bornes min / max, valeur par défaut, auteur, date),
relus en mémoire à chaque modification ; la valeur par défaut vient du code, la base ne contient que ce qui a été
changé :

| Clé | Défaut | Bornes |
|---|---|---|
| `llm.failover.max-attempts` | 3 | 1–5 |
| `llm.failover.max-key-attempts` | 2 | 1–5 |
| `llm.quarantine.threshold` / `.initial` / `.max` | 3 / 60 s / 10 min | |
| `llm.provider-key.rejected-quarantine` | 1 h | |
| `llm.max-duration` | 10 min | ≤ `spring.mvc.async.request-timeout` − 1 min (contrôlé) |
| `llm.sse-keepalive` | 15 s | 5–60 s |
| `llm.admin-spend-alert-eur` | 100 | |
| `llm.retention.history` / `.after-last-activity` | 90 j / 180 j | ≥ 30 j |
| `llm.keys.max-active-per-account` | 10 | 1–50 |
| `llm.device-key.ttl` / `.rotation-overlap` | 90 j / 24 h | |
| `credits.purchase.validity-default` | 365 j | |
| `credits.checkout.max-pending` | 5 | |
| `subscription.grace-period` | 7 j | 0–30 j |

Le schéma reçoit donc :

```sql
CREATE TABLE einvoicing_platform (
    id uuid DEFAULT gen_random_uuid() PRIMARY KEY,
    code text NOT NULL UNIQUE,                  -- identifiant de l'adaptateur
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

CREATE TABLE app_setting (
    key text PRIMARY KEY,
    value jsonb NOT NULL,
    updated_by uuid NOT NULL REFERENCES app_user(id),
    updated_at timestamptz NOT NULL DEFAULT now()
);
```

Toutes ces écritures passent par `llm_admin_event` (avant / après, sans secret).

### 20.13 Plugin Obsidian

Aucun paiement dans le plugin : il ouvre `/compte/credits` dans le navigateur (`topup_url` de `/llm/v1/usage`) ;
le message de `429 insufficient_quota` contient ce lien. Le solde (inclus + portefeuille) est lu par `/usage`.

---

## 21. Inventaire des API

### 21.1 Côté client

| Authentification | Méthode et route | Rôle | § |
|---|---|---|---|
| Clé API (`Bearer alx_`) | `GET /llm/v1/models`, `GET /llm/v1/models/{id}` | découverte des routes, prix client, défaut | 4.2 |
| | `POST /llm/v1/chat/completions` | consommation (stream / non-stream, bascule) | 4.3 |
| | `GET /llm/v1/usage` | solde (inclus + portefeuille), limites, consommation de la période | 4.4 |
| Jeton DPoP de l'appareil | `GET /desktop/v1/llm/config` | ce que le plugin écrit dans Copilot | 19.3 |
| | `GET`, `POST`, `DELETE /desktop/v1/llm/key` | clé de l'appareil : état, création / rotation, révocation | 19.3 |
| Session du site (+ CSRF) | `GET /account/llm/usage` | période en cours + 12 périodes, ventilation par clé et par route | 9.4 |
| | `GET /account/llm/usage.csv?from&to` | export (ré-imputation interne au cabinet) | 21.1 |
| | `GET /account/llm/requests?from&to&cursor` | journal des requêtes conservées (date, route, tokens, montant, statut — jamais de contenu) | 13 |
| | `GET`, `POST /account/llm/keys` ; `PATCH`, `DELETE /account/llm/keys/{id}` | clés personnelles (affichées une fois) et d'appareil | 9.4 |
| | `PUT /account/llm/alerts` | préférences d'alerte | 10 |
| | `GET /account/llm/wallet` | lots (origine, restant, expiration), mouvements paginés | 20.3 |
| | `GET /account/llm/packs` | catalogue des recharges (prix HT / TTC, crédits, validité) | 20.4 |
| | `POST /account/llm/checkout` | achat d'une recharge → page de paiement | 20.5 |
| | `GET /account/llm/purchases`, `GET /account/llm/purchases/{id}` | achats, état, facture | 20.5 |
| | `GET /account/llm/plans` | offres vendables | 20.4 |
| | `GET /account/llm/subscription` | abonnement : offre, état, période, résiliation prévue | 20.9 |
| | `POST /account/llm/subscription/checkout` | souscription → page du prestataire | 20.9 |
| | `POST /account/billing/portal` | page du prestataire (carte, factures, résiliation) | 20.9 |
| | `GET /account/llm/invoices` | factures et avoirs (numéro, date, montant, état) | 20.12 |
| | `GET /account/llm/invoices/{id}.pdf` | la facture Factur-X (session du titulaire uniquement) | 20.12 |
| | `PUT /account/billing` (existant) | profil de facturation → copié chez le prestataire | 20.8 |
| Public (signé) | `POST /payments/webhook/{provider}` | événements du prestataire | 20.7 |

### 21.2 Côté admin : ce qui se lit, ce qui s'écrit

Principe : on **écrit la configuration et les décisions** ; on **ne modifie jamais l'historique** (consommation,
grand livre, achats, événements) — on le corrige par un **nouveau** mouvement tracé.

| Domaine | Lecture | Écriture | Routes |
|---|---|---|---|
| Fournisseurs | tout sauf les clés | création, modification, suppression si inutilisé | §5.4 |
| Clés des fournisseurs | libellé, rang, 4 derniers caractères, état, usage par clé | ajout, remplacement (écriture seule), rang, activation, retrait, test, sortie de quarantaine | §5.4, 5.6 |
| Routes | tout, santé, prix | création, modification, priorités, défaut, marge en lot, suppression si inutilisée | §5.4 |
| Offres | tout | création, modification (prix, budget, limites, seuils, vendable), suppression si non rattachée | §5.4 |
| Taux de change | historique | ajout daté (pas de modification) | §5.4 |
| Recharges (catalogue) | tout | `GET`, `POST /admin/llm/packs` ; `PATCH /admin/llm/packs/{id}` (activer, prix, crédits, référence prestataire) ; `POST …/{id}/check` (prix chez le prestataire) ; pas de suppression (achats liés) | 20.4, 20.14 |
| Compte : accès au routeur | droits (source, offre, dates) et rôle `LLM_ROUTER` | accès manuel (offre, échéance, motif), retrait d'un accès manuel ; jamais le rôle directement | 9.5 |
| Compte : limites | surcharge | `PUT`, `DELETE /admin/users/{id}/llm-limits` (budget, débit, UE, suspension) | §5.4 |
| Compte : clés | liste, dernier usage | révocation | §5.4 |
| Compte : consommation | périodes, requêtes conservées | — (lecture seule) | §5.4 |
| Compte : portefeuille | `GET /admin/users/{id}/llm-wallet` (lots, mouvements) | `POST /admin/users/{id}/llm-credits {amount, validityDays, reason}` (geste / compensation → lot) ; `POST /admin/users/{id}/llm-credits/adjust {amount, reason}` (correction signée, motif obligatoire) | 20.3 |
| Compte : abonnement | `GET /admin/users/{id}/llm-subscription` | `POST …/cancel {atPeriodEnd}` | 20.9 |
| Achats | `GET /admin/llm/purchases?status&from&to&userId`, détail avec événements liés | `POST /admin/llm/purchases/{id}/refund` ; `POST …/sync` (relit l'état chez le prestataire) | 20.6 |
| Factures et avoirs | `GET /admin/llm/invoices?from&to&kind&userId`, détail, PDF ; `GET /admin/llm/invoices/export?from&to` (CSV + PDF pour l'expert-comptable) ; contrôle de la numérotation (`GET /admin/llm/invoices/sequence-check`) | **aucune modification** ; `POST /admin/llm/invoices/{id}/credit-note {amountCents?, reason}` (avoir manuel, ex. geste commercial) ; `POST /admin/llm/invoices/{id}/einvoice/retry` (transmission, quand elle existera) | 20.12 |
| Identité du vendeur | versions de `billing_seller` | `POST /admin/billing/seller` (nouvelle version datée, jamais de modification d'une version utilisée), `POST /admin/billing/seller/preview` (spécimen) | 20.14 |
| Plateforme de facturation électronique | configuration (sans secret), état, dernier test | création, modification, identifiants (écriture seule), test, activation | 20.14 |
| Réglages d'exploitation | `GET /admin/settings` (valeur, défaut, bornes, auteur) | `PATCH /admin/settings` | 20.14 |
| Événements de paiement | `GET /admin/payments/events?status&type&from&to`, détail | `POST /admin/payments/events/{provider}/{id}/replay` (relu chez le prestataire, retraité de façon idempotente) | 20.7 |
| Prestataire | `POST /admin/payments/test` (`healthCheck`) | — | 20.7 |
| Supervision | `GET /admin/llm/dashboard` (période : chiffre d'affaires HT, crédits vendus / consommés / expirés, coût d'achat, marge brute, passif de crédits, comptes actifs, premiers consommateurs, taux de bascule, routes en quarantaine) ; usage agrégé et CSV ; santé ; alertes ; événements admin | remise en service d'une route | §5.4 |
| Comptabilité | `GET /admin/llm/ledger/liability?month` (vendus, consommés, expirés, remboursés, restants) ; `GET /admin/llm/ledger/check` (invariants de §20.3 à la demande) | — | 20.12 |
| Tests | — | tests fournisseur, route, toutes routes, simulation, e-mails, prestataire | §5.4 |

Toute écriture admin → `llm_admin_event` (avant / après, motif, sans secret) ; ajustements et gestes portent un
motif obligatoire et apparaissent dans le grand livre avec l'admin auteur.

---

## 22. Questions ouvertes

1. Offres IA de lancement (essai, essentiel, cabinet…) : budgets et routes ouvertes — valeurs saisies par l'admin.
2. Plancher par requête (`min_charge`) : utile ou 0 partout ?
3. Seuil d'alerte de dépense globale pour les admins (`alex.llm.admin-spend-alert-eur`).
4. Durée d'attente des streams au déploiement : 2 min (proposé) ou plus ?
5. RLS sur les tables `llm_*` comme pour le backup ?
6. Liste initiale des fournisseurs et des routes, et leur **ordre de priorité** (donc le modèle par défaut).
7. Copilot : le plugin peut-il écrire la clé dans le trousseau d'Obsidian à la place de Copilot (à vérifier dans
   le code de Copilot) ? Sinon, repli « clé affichée une fois + copier ».
8. Copilot appelle-t-il le fournisseur depuis le moteur de rendu (CORS `app://obsidian.md` nécessaire) ou via
   `requestUrl` ?

Ne sont **pas** des questions de conception (valeurs saisies par l'admin, §20.14) : identité de facturation et
régime de TVA, prix des recharges et des abonnements, plateforme de facturation électronique, limites des offres,
des comptes et des clés des fournisseurs. **À saisir avant l'ouverture** : identité du vendeur, au moins une
offre et une recharge actives, au moins un fournisseur avec une clé et une route.
