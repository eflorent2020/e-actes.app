---
title: 'Qu’est-ce qu’un serveur MCP ?'
slug: qu-est-ce-qu-un-serveur-mcp
description: 'Le protocole qui permet à un assistant IA d’aller lire le droit au lieu de l’inventer. Ce que mcp.alex-app.fr lui ouvre, et comment il s’en sert sur un dossier anonymisé, sans qu’aucun nom de client ne quitte le cabinet.'
categorie: Guide
date: 2026-12-21
lecture: 9 min
ordre: 2
---

Un assistant IA ne sait que deux choses : ce qu’il a appris pendant son entraînement, et ce qu’on lui donne à
lire au moment où il répond. Sur le droit, la première ne suffit pas. Ses connaissances s’arrêtent à une date,
mélangent les versions d’un même article, et un assistant qui n’a pas la source sous les yeux peut citer avec
aplomb un arrêt qui n’existe pas.

Un **serveur MCP** est la façon de lui donner la source : des outils qu’il peut appeler pour aller lire,
lui-même, un article de code ou une décision de justice avant de répondre.

## MCP, en une phrase

**MCP** signifie _Model Context Protocol_, « protocole de contexte pour les modèles ». C’est un standard
ouvert, publié par Anthropic fin 2024 et adopté depuis par de nombreux assistants, qui décrit comment un
assistant IA se branche sur des sources et des outils extérieurs.

On le compare souvent à une prise standard : de la même manière qu’un câble USB-C branche n’importe quel
appareil sur n’importe quel chargeur, MCP branche n’importe quel assistant compatible sur n’importe quel
serveur MCP. Le serveur n’a pas à être écrit pour un assistant particulier.

## Comment ça marche

Trois acteurs, toujours les mêmes :

| Acteur             | Rôle                                                                                    |
| ------------------ | --------------------------------------------------------------------------------------- |
| **Vous**           | vous posez une question, en français, à votre assistant                                 |
| **L’assistant**    | il comprend la question et décide de quelles sources il a besoin                        |
| **Le serveur MCP** | il annonce ses outils, les exécute quand l’assistant les appelle et renvoie le résultat |

Chaque outil est décrit par un nom, une phrase qui dit à quoi il sert, et les informations qu’il attend : par
exemple « lire un article de code : numéro de l’article, nom du code, date ». L’assistant lit ces descriptions,
choisit l’outil utile, remplit les paramètres et l’appelle. La réponse revient sous forme de texte et entre
dans ce qu’il a sous les yeux : c’est de l’**ingénierie de contexte**, faite au moment de la question.

Le point important pour un avocat : **l’assistant ne transmet au serveur que les paramètres de l’outil**. Pour
lire l’article 271 du Code civil, il envoie « article 271, Code civil », pas le dossier dans lequel il
travaille.

## mcp.alex-app.fr : le droit français pour votre assistant

`https://mcp.alex-app.fr/mcp` est le serveur MCP d’alex-app.fr. Il sert les données ouvertes du droit
français : les textes consolidés de Légifrance, publiés par la Direction de l’information légale et
administrative (DILA), et les décisions de justice de Judilibre, la base de la Cour de cassation.

Ce qu’il permet à votre assistant :

| L’assistant peut…                                                            | Par exemple                                                                     |
| ---------------------------------------------------------------------------- | ------------------------------------------------------------------------------- |
| chercher dans Légifrance **par mots-clés**                                   | les textes sur la prestation compensatoire, quand la référence n’est pas connue |
| lire un texte dans sa version **à une date donnée**                          | l’article 271 du Code civil tel qu’il était au jour des conclusions             |
| chercher des décisions avec les filtres officiels                            | chambre, formation, solution, période, publication au Bulletin                  |
| lire le texte intégral d’une décision                                        | dans sa version pseudonymisée, telle que publiée                                |
| trouver les décisions **qui visent un article**                              | les arrêts rendus au visa de l’article 271, les plus récents d’abord            |
| sur une question de droit, réunir la jurisprudence **pertinente et récente** | deux listes, dédupliquées, pour ne pas manquer un revirement                    |
| connaître les valeurs possibles d’un filtre                                  | la liste des chambres, des solutions, des cours d’appel                         |

Chaque réponse commence par une ligne de référence : identifiant du texte, état, date d’entrée en vigueur ; pour
une décision, juridiction, chambre, date, numéro de pourvoi. C’est cette ligne qui voyage jusqu’à la réponse de
l’assistant, et qui vous permet de vérifier.

L’accès passe par votre **compte alex-app.fr** et sa clé d’accès : ils ne servent qu’à réguler l’accès au service. Vos dossiers, eux,
ne passent par aucun serveur Alex.

## Sur un dossier anonymisé : un exemple

Le cabinet reçoit les conclusions adverses n°2 dans une procédure de divorce devant le juge aux affaires
familiales du tribunal judiciaire de Lyon. La partie adverse conteste le montant de la prestation
compensatoire.

**1. Vous anonymisez le dossier.** Clic droit, « Anonymiser » : une copie part dans le bac à sable. Votre
cliente y devient `CMA_1`, son époux `JDU_1`. Les dates, les montants, la juridiction et le numéro RG restent
lisibles.

**2. Vous demandez à l’assistant :** « Critique les conclusions adverses n°2 du dossier 2026-014. »

**3. L’assistant lit la copie**, puis interroge mcp.alex-app.fr :

| Ce qu’il cherche                    | Ce qui part vers mcp.alex-app.fr                                    |
| ----------------------------------- | ------------------------------------------------------------------- |
| le texte invoqué, à la bonne date   | « article 271, Code civil, version au 18 décembre 2026 »            |
| la jurisprudence qui l’applique     | « décisions au visa de l’article 271 du Code civil »                |
| l’état du droit sur la question     | « prestation compensatoire, durée du mariage, disparité, critères » |
| une décision citée par l’adversaire | le numéro de pourvoi cité dans les conclusions                      |

**4. Il rédige une note de critique** dans la copie : les moyens faibles, les références à corriger, la
jurisprudence plus récente ou contraire, chaque décision citée avec sa juridiction, sa date et son numéro.

**5. Vous relisez**, vérifiez les décisions retenues, et rapatriez la note dans le dossier réel si vous le
décidez.

Rien de ce qui est parti vers le serveur ne nomme votre cliente : une recherche juridique n’a pas besoin de
noms. Et parce que l’anonymisation garde les dates, les recherches restent précises : l’assistant sait
quelle version du texte lire.

## Ce qui part, ce qui ne part pas

| Part vers mcp.alex-app.fr                                   | Ne part jamais vers mcp.alex-app.fr            |
| ----------------------------------------------------------- | ---------------------------------------------- |
| des références : un article, un code, un numéro de décision | le texte des conclusions ou des pièces         |
| des questions de droit, en notions                          | les noms des parties, même sous forme de jeton |
| des filtres : chambre, solution, période                    | le dossier, ses faits, sa correspondance       |

Deux garde-fous se cumulent. D’abord une **règle écrite** : `AGENTS.md`, que l’assistant lit avant toute
chose, lui interdit de mettre un nom ou un fait du dossier dans une recherche. C’est une consigne, pas une
barrière technique. Ensuite la **copie anonymisée** : même si l’assistant s’écartait de la consigne, il ne
pourrait transmettre que des jetons, puisque c’est tout ce qu’il a lu.

Côté serveur, mcp.alex-app.fr **ne stocke pas les recherches** et ne transmet aucune donnée personnelle : il ne
garde que le volume d’utilisation de votre compte. Le logiciel est open source : vous pouvez le vérifier.

Reste un point à garder en tête : ce que l’assistant lit dans le bac à sable est envoyé au fournisseur du
modèle d’IA que vous avez choisi, comme pour toute conversation avec un assistant. C’est précisément pour cela
qu’il ne travaille que sur une copie anonymisée.

## Ce que ça change pour l’avocat

- **Des citations vérifiables.** Chaque texte et chaque décision arrive avec son identifiant et sa date.
- **Le droit à la bonne date.** L’assistant lit la version de l’article applicable au jour de l’acte, pas la
  version d’aujourd’hui.
- **La jurisprudence récente et contraire.** L’outil de recherche par question réunit les décisions
  pertinentes et les plus récentes, pour ne pas manquer un revirement.

Mais un assistant qui cite n’est pas un assistant qui vérifie. Les outils donnent l’identifiant et la date pour
que la vérification soit possible, pas pour qu’elle devienne facultative.

## Les limites, dites franchement

- L’assistant ne filtre pas encore la jurisprudence par siège de juridiction (une cour d’appel donnée).
- Judilibre ne contient que ce qu’il publie : une décision absente de la base n’existe pas pour le serveur.
- Les décisions sont pseudonymisées par leur source, pas par alex-app.fr.
- Rien ne remplace la vérification sur la publication officielle quand une date ou une rédaction est
  contestée.

## Pour l’utiliser

1. Installez Obsidian et le coffre de départ (alex-app.fr et l’interface de travail avec l’assistant IA) : la marche à suivre est sur la page [Démarrer](/demarrer).
2. Connectez votre compte alex-app.fr, qui ouvre l’accès à mcp.alex-app.fr.
3. Anonymisez un dossier et posez votre question à l’assistant. Le détail du parcours est sur la page
   [Workflow assistant IA](/assistant-ia).
