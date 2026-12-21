---
title: "Qu’est-ce qu’Obsidian ?"
slug: qu-est-ce-qu-obsidian
description: "L’application sur laquelle repose e-actes.app, expliquée à un avocat : un dossier de fichiers sur votre disque, des notes reliées entre elles, et des modules qui en font un outil de cabinet."
categorie: Guide
date: 2026-12-21
lecture: 6 min
ordre: 1
---

Obsidian est une application de prise de notes. Elle ne range pas vos notes dans un compte en ligne ni dans
une base de données : chaque note est un **fichier texte** posé dans un **dossier de votre ordinateur**.
Obsidian vous donne une belle manière de les écrire, de les relier et de les retrouver.

C’est ce principe qui en fait un bon socle pour un cabinet, et la raison pour laquelle e-actes.app est
construit dessus.

## Le coffre : un dossier, rien de plus

Dans Obsidian, l’ensemble de vos notes s’appelle un **coffre** (*vault* en anglais). Un coffre est un dossier
ordinaire : vous pouvez l’ouvrir dans l’explorateur de fichiers de Windows ou le Finder du Mac, le copier sur
un disque de sauvegarde, le déplacer.

Pour un cabinet, le coffre contient tout : dossiers clients, procédures, actes, pièces, courriels, délais.
e-actes.app y crée une arborescence fixe, par exemple :

| Dossier du coffre | Contenu |
|---|---|
| `00 A classer` | courriels et fichiers importés, en attente de classement |
| `10 Dossiers` | un sous-dossier par affaire |
| `15 Bac à sable` | les copies anonymisées, seules lisibles par l’assistant IA |
| `60 Documentation` | jurisprudence, modèles d’actes, modèles Word |
| `70 Archives` | les dossiers clos |

## Une note : du texte, au format Markdown

Chaque note est un fichier `.md`, écrit en **Markdown** : du texte brut, avec quelques conventions simples.
Un `#` en début de ligne fait un titre, deux astérisques mettent un mot en **gras**, un tiret commence une
liste. Obsidian affiche le résultat mis en forme ; le fichier, lui, reste lisible par n’importe quel éditeur
de texte.

Conséquence pratique : **vos dossiers ne dépendent pas d’Obsidian**. Si l’application disparaissait demain,
vos notes resteraient des fichiers texte, lisibles dans vingt ans, sans conversion et sans export.

## Des notes reliées entre elles

Obsidian sait relier les notes. Un nom entre doubles crochets, `[[Claire MARTIN]]`, crée un lien vers la
fiche de cette personne. Chaque note affiche aussi les notes qui pointent vers elle (les **rétroliens**).

e-actes.app s’en sert partout : une pièce pointe vers son dossier, un acte vers sa procédure, un délai vers
l’acte qui l’a fait courir. Depuis la fiche d’un confrère, on retrouve tous les dossiers où il intervient.

## Des propriétés : la fiche en tête de note

En haut de chaque note, Obsidian peut afficher des **propriétés** : des champs nommés, avec un type (texte,
nombre, date, liste, lien). Pour un délai, par exemple :

| Propriété | Valeur |
|---|---|
| `dossier` | `[[2026-014 Martin c. Dupont]]` |
| `echeance` | `2026-12-21` |
| `base_legale` | CPC art. 641, 642 |

Ces propriétés sont écrites dans le fichier lui-même, en tête du texte. e-actes.app les contrôle : une date
mal saisie ou un lien cassé est signalé dans un bandeau, avec une correction en un clic.

## Des tableaux de bord : les Bases

Les **Bases** sont une fonction intégrée d’Obsidian : des vues en tableau qui rassemblent les notes selon
leurs propriétés, comme un tableur qui se remplirait tout seul. e-actes.app livre ses tableaux de bord sous
cette forme : agenda, délais en retard, audiences de la semaine, factures impayées.

Une Base ne copie rien : elle lit les notes. Modifier une échéance dans la note du délai met à jour
l’agenda.

## Des modules : ce qui fait d’Obsidian un outil de cabinet

Obsidian s’enrichit de **modules complémentaires** (*plugins*). Certains sont intégrés à l’application ;
d’autres, dits **communautaires**, sont écrits par des développeurs indépendants et s’installent depuis
Obsidian.

e-actes.app est un module communautaire. Il s’appuie sur deux autres modules :

- **Claudian**, qui intègre un assistant IA dans Obsidian, avec votre propre clé d’API ;
- **Templater**, pour la génération de documents à partir de modèles.

> Un module communautaire s’exécute sur votre ordinateur avec les mêmes droits qu’Obsidian : il peut lire
> les fichiers du coffre et se connecter à Internet. N’installez que des modules dont vous connaissez
> l’auteur. Le code d’e-actes.app est public, sous licence libre GPL-3.0 : il peut être audité.

## Ce que coûte Obsidian

L’application est gratuite, y compris pour un usage professionnel ; une licence commerciale facultative
permet de soutenir l’éditeur. Deux services en ligne sont payants et **facultatifs** : la synchronisation
entre appareils (Obsidian Sync, chiffrée de bout en bout) et la publication de notes sur le Web. Les
conditions évoluent : vérifiez-les sur [obsidian.md](https://obsidian.md).

e-actes.app ne demande ni l’un ni l’autre. La synchronisation du coffre entre plusieurs postes est un choix
du cabinet : Obsidian Sync, un serveur de fichiers, un disque réseau. Ce choix relève du secret
professionnel : un coffre contient des données de clients.

## Sur quels appareils

Obsidian existe pour Windows, macOS et Linux, et en application mobile pour iPhone et Android.
**e-actes.app ne fonctionne que sur ordinateur** : il utilise des fonctions de l’application de bureau
(accès aux fichiers du bureau, à Outlook, à Word).

## Le vocabulaire en un coup d’œil

| Terme | Ce que c’est |
|---|---|
| Coffre | le dossier qui contient toutes les notes du cabinet |
| Note | un fichier texte `.md` |
| Markdown | les conventions d’écriture du texte (titres, gras, listes) |
| Lien | `[[Nom d'une note]]`, un renvoi vers une autre note |
| Propriétés | les champs en tête de note (date, client, RG…) |
| Base | une vue en tableau des notes, selon leurs propriétés |
| Module | une extension d’Obsidian, comme e-actes.app |

## Pour commencer

1. Téléchargez Obsidian sur [obsidian.md](https://obsidian.md) et installez-le.
2. Créez un coffre pour le cabinet, dans un dossier que vous sauvegardez.
3. Installez e-actes.app : la marche à suivre est sur la page [Démarrer](/demarrer). Au premier lancement, le
   plugin crée les dossiers du cabinet et les tableaux de bord, sans toucher à ce qui existe déjà.
