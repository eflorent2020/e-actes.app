---
title: 'Qu’est-ce qu’Obsidian ?'
slug: qu-est-ce-qu-obsidian
description: 'La philosophie de la méthode du Zettelkasten qui inspire l’application.'
categorie: Guide
date: 2026-12-21
lecture: 11 min
ordre: 1
---

Obsidian est une application de prise de notes. Elle ne range pas vos notes dans un compte en ligne ni dans
une base de données : chaque note est un **fichier texte** posé dans un **dossier de votre ordinateur**.
Obsidian vous donne une manière agréable de les écrire, de les relier et de les retrouver.

Dit ainsi, c’est modeste. Mais derrière ce choix il y a une philosophie, une culture et une méthode de
travail vieille de plusieurs décennies. Ce sont elles qui nous ont fait choisir Obsidian pour la profession
d’avocat, et pour faire travailler une intelligence artificielle sur des dossiers.

## Une philosophie : le fichier avant l’application

Obsidian a été lancé en 2020 par Shida Li et Erica Xu. Son principe tient en une idée, que Steph Ango, qui
dirige aujourd’hui l’application, a résumée sous la formule **« file over app »**, le fichier avant
l’application : si l’on veut que ce que l’on écrit dure, il faut l’écrire dans des fichiers que l’on
contrôle, dans un format que n’importe quel outil saura relire. Les applications passent ; les fichiers
restent.

Trois engagements en découlent :

- **Local d’abord.** Vos notes sont sur votre disque. Obsidian fonctionne sans connexion et sans compte ;
  rien ne transite par ses serveurs, sauf si vous choisissez son service de synchronisation.
- **Un format ouvert.** Du texte brut, au format Markdown, que vous pouvez ouvrir avec le Bloc-notes, et
  qui le sera encore dans vingt ans.
- **Pas d’enfermement.** Quitter Obsidian ne demande aucune exportation : vos fichiers sont déjà là.

L’éditeur revendique aussi de ne dépendre d’aucun investisseur : l’application est financée par ses
utilisateurs. Pour un outil auquel on confie des dossiers sur des années, c’est un gage de stabilité.

Pour un avocat, ces principes ne sont pas une préférence de technicien. Le dossier appartient au cabinet,
doit être conservé longtemps, et ne doit pas dépendre de la survie ou des conditions tarifaires d’un éditeur
de logiciel.

## Une culture : penser avec ses notes

Autour d’Obsidian s’est formée une communauté nombreuse de chercheurs, d’écrivains, d’ingénieurs, d’étudiants,
qui partagent une conviction : **une note n’est pas un pense-bête, c’est un outil de réflexion**. On parle de
« gestion des connaissances personnelles », ou de « second cerveau » : un ensemble de notes reliées qui
grandit avec le temps et que l’on interroge pour penser plus loin.

Cette communauté écrit et partage ses méthodes, ses modèles, et surtout ses modules : des milliers
d’extensions qui adaptent Obsidian à un métier. alex-app.fr en est une, écrite pour les cabinets d’avocats.

## Le Zettelkasten : la méthode derrière les liens

La plupart de ces méthodes descendent d’une même source : le **Zettelkasten**, littéralement « boîte à
fiches », du sociologue allemand **Niklas Luhmann** (1927-1998). Pendant des décennies, Luhmann a rédigé
quelque 90 000 fiches, rangées dans des tiroirs de bois. Il attribuait à ce dispositif une part essentielle
de son œuvre, considérable : il le décrivait comme un partenaire de travail.

Sa méthode repose sur quelques règles simples :

1. **Une idée par fiche**, écrite avec ses propres mots, assez complète pour être comprise seule.
2. **Un identifiant stable** pour chaque fiche, qui ne change jamais, de sorte qu’on puisse toujours la
   citer.
3. **Des renvois** d’une fiche à l’autre : la valeur d’une fiche tient autant à ses liens qu’à son contenu.
4. **Une structure qui émerge** des liens, plutôt qu’un classement décidé à l’avance.

Obsidian est, au fond, un Zettelkasten numérique : la note remplace la fiche, le lien `[[…]]` remplace le
renvoi au crayon, et l’application montre les notes qui pointent vers celle que vous lisez.

## Pourquoi c’est la méthode de l’avocat

Un juriste reconnaîtra sans peine ces règles : **le droit est déjà un réseau de renvois**. Un article de code
renvoie à d’autres articles ; un arrêt vise des textes et cite des précédents ; des conclusions renvoient à
des pièces, et un bordereau leur donne un numéro qui ne change plus. Tout étudiant en droit a appris à
rédiger des fiches d’arrêt.

Le dossier d’un cabinet a la même forme :

| Zettelkasten             | Dossier d’avocat dans alex-app.fr                                          |
| ------------------------ | -------------------------------------------------------------------------- |
| une idée par fiche       | une pièce, un acte, un délai, une audience, une personne par note          |
| un identifiant stable    | le numéro de dossier, le numéro RG, le numéro de pièce jamais réattribué   |
| des renvois              | la pièce pointe vers son dossier, le délai vers l’acte qui l’a fait courir |
| une structure qui émerge | depuis la fiche d’un confrère, tous les dossiers où il intervient          |

Les logiciels de gestion de cabinet rangent ces éléments dans des tables, derrière des écrans de saisie.
Obsidian les garde sous la forme que le juriste manipule déjà : des documents qui se citent les uns les
autres. alex-app.fr ajoute les règles du métier : le schéma des propriétés, le calcul des délais, la
numérotation des bordereaux, les contrôles.

## Concrètement : comment Obsidian range un cabinet

### Le coffre : un dossier, rien de plus

Dans Obsidian, l’ensemble de vos notes s’appelle un **coffre** (_vault_ en anglais). Un coffre est un dossier
ordinaire : vous pouvez l’ouvrir dans l’explorateur de fichiers de Windows ou le Finder du Mac, le copier sur
un disque de sauvegarde, le déplacer.

Pour un cabinet, le coffre contient tout : dossiers clients, procédures, actes, pièces, courriels, délais.
alex-app.fr y crée une arborescence fixe, par exemple :

| Dossier du coffre  | Contenu                                                    |
| ------------------ | ---------------------------------------------------------- |
| `00 A classer`     | courriels et fichiers importés, en attente de classement   |
| `10 Dossiers`      | un sous-dossier par affaire                                |
| `15 Bac à sable`   | les copies anonymisées, seules lisibles par l’assistant IA |
| `60 Documentation` | jurisprudence, modèles d’actes, modèles Word               |
| `70 Archives`      | les dossiers clos                                          |

### Une note : du texte, au format Markdown

Chaque note est un fichier `.md`, écrit en **Markdown** : du texte brut, avec quelques conventions simples.
Un `#` en début de ligne fait un titre, deux astérisques mettent un mot en **gras**, un tiret commence une
liste. Obsidian affiche le résultat mis en forme ; le fichier, lui, reste lisible par n’importe quel éditeur
de texte.

### Des liens et des rétroliens

Un nom entre doubles crochets, `[[Claire MARTIN]]`, crée un lien vers la fiche de cette personne. Chaque
note affiche aussi les notes qui pointent vers elle : les **rétroliens**. C’est le renvoi du Zettelkasten,
dans les deux sens.

### Des propriétés : la fiche en tête de note

En haut de chaque note, Obsidian peut afficher des **propriétés** : des champs nommés, avec un type (texte,
nombre, date, liste, lien). Pour un délai, par exemple :

| Propriété     | Valeur                          |
| ------------- | ------------------------------- |
| `dossier`     | `[[2026-014 Martin c. Dupont]]` |
| `echeance`    | `2026-12-21`                    |
| `base_legale` | CPC art. 641, 642               |

Ces propriétés sont écrites dans le fichier lui-même, en tête du texte. alex-app.fr les contrôle : une date
mal saisie ou un lien cassé est signalé dans un bandeau, avec une correction en un clic.

### Des tableaux de bord : les Bases

Les **Bases** sont une fonction intégrée d’Obsidian : des vues en tableau qui rassemblent les notes selon
leurs propriétés, comme un tableur qui se remplirait tout seul. alex-app.fr livre ses tableaux de bord sous
cette forme : agenda, délais en retard, audiences de la semaine, factures impayées. Une Base ne copie rien :
elle lit les notes.

### Des modules

Obsidian s’enrichit de **modules complémentaires** (_plugins_). Certains sont intégrés à l’application ;
d’autres, dits **communautaires**, sont écrits par des développeurs indépendants. alex-app.fr est un module
communautaire ; il s’appuie sur **Templater**, pour les modèles d’actes, et sur **Copilot**, qui
lui sert d’interface de travail avec l’assistant d’intelligence artificielle. C’est vous qui choisissez le
modèle d’IA qui répond (voir [L’assistant IA : notre solution Mistral, ou votre propre fournisseur](/ressources/apportez-votre-ia)).

> Un module communautaire s’exécute sur votre ordinateur avec les mêmes droits qu’Obsidian : il peut lire
> les fichiers du coffre et se connecter à Internet. N’installez que des modules dont vous connaissez
> l’auteur. Le code d’alex-app.fr est public, sous licence libre AGPL-3.0 : il peut être audité.

## Le meilleur format pour l’IA : l’ingénierie de contexte

Un assistant IA ne sait que ce qu’on lui donne à lire au moment où il répond. L’**ingénierie de contexte**,
c’est l’art de choisir ce qu’il lit : les bons documents, les bonnes règles, dans la bonne quantité. Trop
peu, il invente ; trop, il se perd. Les choix d’Obsidian, faits bien avant l’IA, se révèlent être exactement
ceux qu’il faut.

- **Du texte, que l’IA lit nativement.** Un modèle de langage lit du texte. Le Markdown est sa langue
  maternelle : pas de conversion, pas de perte de mise en forme, pas de PDF à déchiffrer.
- **Des notes à la bonne taille.** Une note par pièce, par délai, par acte : l’assistant peut lire le
  bordereau et les deux pièces utiles, au lieu d’un dossier entier de trois cents pages.
- **Des liens à suivre.** Comme un collaborateur, l’assistant part de l’acte, suit le lien vers la
  procédure, puis vers les pièces citées. Le réseau de notes lui sert de plan.
- **Des faits sans ambiguïté.** Une propriété `echeance: 2026-12-21` ne s’interprète pas : c’est une date.
  Les propriétés donnent à l’IA des faits, là où un texte libre lui laisserait deviner.
- **Des règles écrites.** Les fichiers `AGENTS.md` et `CLAUDE.md`, que tient alex-app.fr à la racine du
  coffre, disent à l’assistant comment le cabinet travaille : ne jamais modifier un acte déposé, ne jamais
  renuméroter une pièce, ne jamais inventer une jurisprudence.
- **Un périmètre que vous tracez.** Puisque tout est fichier, choisir ce que l’IA peut lire revient à
  choisir des dossiers. alex-app.fr la cantonne au bac à sable, où les noms de vos clients ont été remplacés
  par des jetons.

C’est la vraie raison de notre choix : un dossier rangé à la manière du Zettelkasten est à la fois **le
dossier que l’avocat sait lire** et **le contexte dont une IA a besoin**, sans export, sans connecteur, et
sans livrer le secret professionnel.

## Ce que coûte Obsidian

L’application est gratuite, y compris pour un usage professionnel ; une licence commerciale facultative
permet de soutenir l’éditeur. Deux services en ligne sont payants et **facultatifs** : la synchronisation
entre appareils (Obsidian Sync, chiffrée de bout en bout) et la publication de notes sur le Web. Les
conditions évoluent : vérifiez-les sur [obsidian.md](https://obsidian.md).

alex-app.fr ne demande ni l’un ni l’autre. La synchronisation du coffre entre plusieurs postes est un choix
du cabinet : Obsidian Sync, un serveur de fichiers, un disque réseau. Ce choix relève du secret
professionnel : un coffre contient des données de clients.

## Sur quels appareils

Obsidian existe pour Windows, macOS et Linux, et en application mobile pour iPhone et Android.
**alex-app.fr ne fonctionne que sur ordinateur** : il utilise des fonctions de l’application de bureau
(accès aux fichiers du bureau, à Outlook, à Word).

## Le vocabulaire en un coup d’œil

| Terme                  | Ce que c’est                                               |
| ---------------------- | ---------------------------------------------------------- |
| Coffre                 | le dossier qui contient toutes les notes du cabinet        |
| Note                   | un fichier texte `.md`                                     |
| Markdown               | les conventions d’écriture du texte (titres, gras, listes) |
| Lien                   | `[[Nom d'une note]]`, un renvoi vers une autre note        |
| Rétrolien              | une note qui pointe vers celle que vous lisez              |
| Propriétés             | les champs en tête de note (date, client, RG…)             |
| Base                   | une vue en tableau des notes, selon leurs propriétés       |
| Module                 | une extension d’Obsidian, comme alex-app.fr                |
| Zettelkasten           | la méthode de fiches reliées de Niklas Luhmann             |
| Ingénierie de contexte | choisir ce qu’une IA lit avant de répondre                 |

## Pour commencer

1. Téléchargez Obsidian sur [obsidian.md](https://obsidian.md) et installez-le.
2. Créez un coffre pour le cabinet, dans un dossier que vous sauvegardez.
3. Installez alex-app.fr : la marche à suivre est sur la page [Installation](/installation). Au premier lancement, l’application crée les dossiers du cabinet et les tableaux de bord, sans toucher à ce qui existe déjà.
4. Pour aller plus loin avec l’assistant : [le workflow assistant IA](/assistant-ia).
