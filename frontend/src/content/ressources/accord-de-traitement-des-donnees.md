---
title: 'Accord de traitement des données (DPA)'
slug: accord-de-traitement-des-donnees
description: 'L’accord de sous-traitance au sens de l’article 28 du RGPD entre votre cabinet et alex-app.fr : ce que nous traitons pour vous, ce que nous ne voyons jamais, nos sous-traitants et nos engagements.'
categorie: Sécurité
date: 2026-12-26
lecture: 12 min
ordre: 5
---

Un cabinet qui confie des données personnelles à un prestataire doit le faire par un contrat qui fixe ce que le
prestataire a le droit d’en faire (article 28 du RGPD). Ce contrat s’appelle un **accord de traitement des
données**, ou *Data Processing Agreement* (DPA). Le voici, pour alex-app.fr.

Il est court parce qu’alex-app.fr traite peu de choses pour vous. L’application s’exécute dans Obsidian, sur votre
ordinateur : **vos dossiers ne passent par aucun serveur d’alex-app.fr**, et pour l’essentiel de votre travail
nous ne sommes pas votre sous-traitant, seulement l’éditeur d’un logiciel que vous utilisez chez vous. Le présent
accord ne couvre que les trois services en ligne qui reçoivent quelque chose de votre poste : la sauvegarde
chiffrée, la reconnaissance de texte (OCR) et le serveur juridique MCP.

## 1. Les parties

**Le responsable du traitement** est le cabinet, ou l’avocat, titulaire du compte alex-app.fr (ci-après « le
cabinet »). C’est lui qui décide pourquoi et comment les données de ses clients sont traitées.

**Le sous-traitant** est l’éditeur d’alex-app.fr : Maître Isabelle Rostaing-Tayard, avocat au Barreau de Lyon,
exerçant à titre individuel, 123 rue Garibaldi, 69006 Lyon, SIREN 529 672 735 (ci-après « alex-app.fr »).
Interlocuteur pour la protection des données : [dpo@alex-app.fr](mailto:dpo@alex-app.fr).

L’accord s’applique dès que le cabinet active l’un des services décrits au point 2, et pour toute la durée de leur
utilisation. Il complète les conditions d’utilisation du compte. Un exemplaire signé peut être demandé à
[dpo@alex-app.fr](mailto:dpo@alex-app.fr).

## 2. Ce que nous traitons pour vous

### La sauvegarde et la synchronisation entre postes

- **Objet** : conserver une copie du coffre du cabinet et la répartir entre ses appareils.
- **Nature du traitement** : stockage de fichiers **chiffrés sur votre poste avant l’envoi**, avec une clé que
  nous n’avons pas. Nous conservons des données que nous ne pouvons pas lire : ni le contenu, ni les noms de
  fichiers, ni les chemins.
- **Données concernées** : tout ce que contient le coffre, donc potentiellement toutes les catégories de données
  d’un dossier d’avocat, y compris des données sensibles (santé, opinions, infractions) au sens des articles 9 et 10
  du RGPD. Elles nous restent inintelligibles.
- **Personnes concernées** : clients, adversaires, témoins, confrères, magistrats, et toute personne citée dans un
  dossier.
- **Ce que nous voyons** : le nombre de fichiers, leur taille chiffrée, le rythme des modifications, le nom que vous
  donnez à chaque appareil.
- **Durée** : le dernier état du coffre, tant que la sauvegarde est active. Un contenu remplacé ou supprimé reste
  trente jours dans le stockage (délai de grâce contre les erreurs et les rançongiciels), puis il est effacé.

Le détail technique est dans
[Sauvegarder un cabinet sans livrer le secret](/ressources/sauvegarde-chiffree-secret-professionnel).

### La reconnaissance de texte (ocr.alex-app.fr)

- **Objet** : extraire le texte d’une pièce (PDF, image, document Word) pour le rendre lisible et cherchable.
- **Nature du traitement** : réception du document, reconnaissance du texte sur nos serveurs, renvoi du résultat.
  Le moteur de reconnaissance est installé chez nous : **le document n’est confié à aucun autre service**.
- **Données concernées** : celles que contient le document que vous choisissez de numériser (ou les nouvelles
  pièces, si vous avez activé la reconnaissance automatique). Elles peuvent être de toute nature.
- **Personnes concernées** : celles qui figurent dans le document.
- **Durée** : le temps de la reconnaissance. **Rien n’est conservé** : ni le document, ni le texte reconnu, ni
  journal des requêtes.

### Le serveur juridique (mcp.alex-app.fr)

- **Objet** : permettre à votre assistant IA de lire les textes et la jurisprudence (Légifrance, Judilibre).
- **Nature du traitement** : réponse à des recherches juridiques : un article, une décision, une question de droit.
- **Données concernées** : en principe aucune donnée personnelle de vos dossiers. Les règles écrites par
  l’application interdisent à l’assistant d’y envoyer un nom ou un fait de dossier ; si une recherche en
  contenait malgré tout, elle ne serait pas conservée.
- **Durée** : les recherches ne sont pas stockées. Seul le volume d’utilisation du compte est gardé, pour
  appliquer le quota.

Le code de ces trois services est public : chacun peut vérifier qu’ils font ce qui est écrit ici, et rien de plus.

## 3. Ce que cet accord ne couvre pas

**Vos dossiers dans Obsidian.** Ils restent sur vos postes. L’anonymisation, le calcul des délais, l’agenda, la
facturation et la conversion des courriels se font localement, sans appel à nos serveurs. Nous n’y avons pas accès.

**Votre fournisseur d’IA.** alex-app.fr ne vend pas d’intelligence artificielle : vous apportez votre modèle (Mistral
Large 4, que nous recommandons, Claude ou un autre), avec la clé et le compte du cabinet. Ce que l’assistant lit
part directement chez ce fournisseur, sans passer par nous. Le contrat, et l’accord de traitement, se concluent
entre le cabinet et ce fournisseur : consultez le sien. Voir
[Apportez votre agent : nous ne vendons pas d’IA](/ressources/apportez-votre-ia).

**Les services publics et votre messagerie.** Service-Public.fr, l’annuaire des entreprises et votre serveur de
courrier sont appelés directement par votre poste, quand vous les utilisez.

**Votre compte alex-app.fr.** Votre adresse électronique, vos appareils autorisés et vos informations de
facturation (raison sociale, adresse, SIREN, TVA) sont des données que **nous** traitons pour notre propre compte,
afin de gérer l’accès au service et de vous facturer. Nous en sommes responsable de traitement ; notre
[politique de confidentialité](/confidentialite) les décrit.

## 4. Nos engagements

**Nous n’agissons que sur vos instructions.** Ces instructions sont l’utilisation que vous faites des services :
activer la sauvegarde, numériser une pièce, lancer une recherche. Nous ne traitons pas vos données à d’autres fins,
nous ne les vendons pas, nous ne les utilisons pas pour entraîner un modèle. Si une instruction nous paraissait
contraire au RGPD, nous vous le dirions.

**Confidentialité.** Les personnes qui exploitent les services sont tenues au secret. L’éditeur est lui-même avocat,
tenu au secret professionnel. Pour la sauvegarde, la question ne se pose même pas : nous n’avons pas la clé.

**Sécurité (article 32).** Les mesures en place :

- chiffrement de bout en bout de la sauvegarde sur le poste, avec des algorithmes standards (AES-256, courbes
  elliptiques P-256, HMAC, SHA-256), clé propre à chaque appareil et phrase de récupération qui ne quitte jamais
  vos mains ;
- chiffrement TLS de toutes les communications ;
- autorisation de chaque appareil par jeton lié à une clé de l’appareil, révocable depuis le site, et
  impossibilité pour l’assistant IA d’accéder à la sauvegarde ;
- isolation des comptes entre eux dans la base et dans le stockage ;
- bases de données sur réseau privé, jamais exposées ;
- le service qui répond à vos postes n’a pas le droit d’effacer les sauvegardes : seule une tâche séparée, avec
  ses propres identifiants, efface les contenus arrivés au terme de leur délai ;
- sauvegarde quotidienne chiffrée du registre de la sauvegarde, avec une restauration d’essai chaque mois ;
- code ouvert, sous licence GPL-3.0, pour que les mesures soient vérifiables.

**Aide au cabinet.** Nous vous aidons, dans la mesure de ce que nous pouvons voir, à répondre aux demandes des
personnes concernées, à mener une analyse d’impact ou à consulter la CNIL. Pour les données de vos dossiers, ces
demandes se traitent en pratique sur votre poste : la sauvegarde reproduit ce que vous y faites, une suppression
locale y est reportée.

**Violation de données.** Si nous constatons une violation touchant les données traitées pour vous, nous vous en
informons **dans les meilleurs délais et au plus tard 48 heures** après en avoir eu connaissance, par courriel, avec
ce que nous savons de sa nature, de ses conséquences probables et des mesures prises. Vous gardez ainsi le temps de
notifier la CNIL dans les 72 heures (article 33). Pour la sauvegarde, rappelons que des données chiffrées, dont la
clé n’a pas fui, sont inintelligibles : l’information de vos clients n’est alors pas requise (article 34, §3, a).

**Audit.** Le code des services est public, et la documentation technique de la sauvegarde aussi. Au-delà, nous
répondons à toute demande d’information justifiée et acceptons un audit par un auditeur tenu au secret, à vos frais,
avec un préavis raisonnable.

## 5. Nos sous-traitants

Le cabinet nous autorise à recourir aux sous-traitants suivants :

| Sous-traitant | Rôle | Localisation des données |
| --- | --- | --- |
| **Scaleway SAS**, 8 rue de la Ville-l’Évêque, 75008 Paris | Hébergement des serveurs, de la base de données et du stockage de la sauvegarde ; exécution de l’OCR et du serveur MCP | France / Union européenne |

Scaleway est une société française, soumise au droit de l’Union, hors de portée des lois extraterritoriales
américaines comme le *CLOUD Act*. Elle est certifiée ISO/IEC 27001 et hébergeur de données de santé (HDS). Ses
obligations envers nous sont fixées par son propre accord de traitement, qui reprend celles de l’article 28 :

- [Accord sur le traitement des données de Scaleway (PDF, en français)](https://www-uploads.scaleway.com/DPA_2024_FR_0230ccdb42.pdf)
- [Trust Center de Scaleway](https://security.scaleway.com/) : certifications et attestations

Les certificats TLS sont délivrés par Let’s Encrypt, qui ne reçoit aucune donnée de vos dossiers.

**Pas de transfert hors de l’Union européenne** pour les données traitées en vertu de cet accord.

Nous vous informerons par courriel, **trente jours à l’avance**, de tout ajout ou remplacement de sous-traitant. Vous
pourrez vous y opposer ; si l’opposition empêche de fournir le service, vous pourrez y mettre fin sans frais. Tout
nouveau sous-traitant sera tenu, par contrat, aux mêmes obligations que nous.

## 6. À la fin du service

Vous pouvez à tout moment arrêter la sauvegarde ou supprimer votre compte, depuis le site. La suppression se confirme
par un lien envoyé par courriel ; elle est alors **immédiate** : la base et le stockage sont vidés en quelques
minutes, et un courriel le confirme.

Vous n’avez rien à nous demander de vous restituer : **vos fichiers sont déjà chez vous**, en clair, dans le format
ouvert d’Obsidian. La sauvegarde n’en est qu’une copie chiffrée.

Restent les sauvegardes de notre propre base, déjà faites. Le contenu de votre coffre n’y figure pas ; ce qui y reste
est chiffré, ne désigne plus rien, et disparaît au fil de leur rotation, en douze mois au plus. Un compte supprimé
n’est jamais restauré.

## 7. Modifications

Toute modification substantielle de cet accord vous est annoncée par courriel trente jours avant d’entrer en
vigueur. La version en vigueur est toujours celle publiée sur cette page.

Une question, une demande de version signée, un doute sur un traitement :
[dpo@alex-app.fr](mailto:dpo@alex-app.fr).

*Version du 26 décembre 2026.*
