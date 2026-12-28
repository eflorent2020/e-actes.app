# Note — changements à prévoir dans le plugin Obsidian (`e-actes-obsidian-plugin`)

Conséquence du lot F1 du frontend ([`SPEC-00-socle.md`](SPEC-00-socle.md), branche `feat/front-socle`) : la page
« Mon compte » n'est plus une page unique à onglets (`/compte#appareils`) mais un espace à **routes**, **sans
compatibilité avec les anciennes adresses** (ni redirection des fragments, ni alias `/compte/abonnements`).

| Rubrique | Avant | Maintenant |
|---|---|---|
| Vue d'ensemble | `/compte` (onglet Facturation) | `/compte` |
| Identité de facturation | `/compte` (onglet Facturation) | `/compte/profil` |
| Appareils | `/compte#appareils` | `/compte/appareils` |
| Sauvegarde chiffrée | `/compte#sauvegardes` | `/compte/sauvegardes` |
| Mot de passe, suppression | — | `/compte/securite` |
| Abonnement, factures, assistant IA | — | `/compte/abonnement`, `/compte/factures`, `/compte/assistant-ia` (écrans d'attente, lots F2 / F3) |

## Constat (relevé au commit `cec4cf0`)

Le plugin n'utilise **que** `/compte`, jamais de fragment : **rien ne casse**. `/compte` existe toujours (vue
d'ensemble, session requise, retour automatique après connexion). Les changements ci-dessous servent à envoyer
l'avocat directement au bon écran et à garder des textes justes.

## À changer

1. **Liens profonds** — `src/auth/config.ts` : en plus de `accountPage`, déclarer les pages utiles, pour les deux
   environnements (production `https://www.alex-app.fr`, local `http://localhost:8085`) et le harnais e2e
   (`test/e2e/harness.ts`, `http://localhost:39095`) :
   - `devicesPage: …/compte/appareils`
   - `backupPage: …/compte/sauvegardes`
   - plus tard (lot F3) : `assistantPage: …/compte/assistant-ia` (clés API, configuration Copilot).

2. **Textes de la sauvegarde** — `src/backup/ui.ts` :
   - l. 326 : « confirmez sur le site : alex-app.fr, « Mon compte », bloc « La sauvegarde chiffrée » » → viser
     la rubrique **Sauvegardes** (`/compte/sauvegardes`), idéalement avec un lien cliquable ;
   - l. 368 : « Appareil perdu ou volé : révoquez-le sur www.alex-app.fr, page « Mon compte » » → lien vers
     `/compte/appareils` ;
   - l. 142 : « affiché sur la page « Mon compte » » → « dans la rubrique Sauvegardes de votre compte ».

3. **Réglages** — `src/settings.ts` l. 753 : le lien « Mon compte sur le site » peut rester sur `/compte` ; ajouter
   à côté des sections Sauvegarde et Appareils leurs liens directs (point 1).

4. **Documentation** — `BACKUP-SPEC.md` (l. 482, 510, 1243) et `REFACTOR.md` (l. 21) : remplacer « la page « Mon
   compte » » par les rubriques `/compte/sauvegardes` et `/compte/appareils`.

5. **Tests** — si un test vérifie l'URL de `accountPage` ou des nouvelles constantes, l'ajuster ; ajouter un test
   que chaque lien profond pointe sur l'hôte de l'environnement choisi (même règle que `consentPage`).

## Sans changement

- `/autoriser` (consentement OAuth de l'app de bureau et de l'assistant) : inchangé.
- API utilisées par le plugin (`/oauth/*`, `/backup/*`, mcp, ocr) : inchangées.

## Côté backend (déjà fait sur la branche)

Les e-mails pointent désormais vers les nouvelles routes : `/compte/abonnement` (ex-`/compte/abonnements`),
`/compte/sauvegardes` (alertes de sauvegarde), `/compte/appareils` (`DEVICE_REVOKED`). Les e-mails déjà envoyés
avec `/compte/abonnements` aboutissent sur la 404 (choix assumé : pas de compatibilité).
