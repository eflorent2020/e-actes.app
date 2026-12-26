---
title: 'Apportez votre agent : pourquoi nous ne vous vendons pas d’IA'
slug: apportez-votre-ia
description: 'alex-app.fr ne fournit pas d’intelligence artificielle : vous apportez votre agent et votre modèle, avec la clé d’accès du cabinet. Nous recommandons Mistral Large 4. Pourquoi ce choix protège votre liberté, la qualité des réponses et le secret professionnel.'
categorie: Nos choix
date: 2026-12-26
lecture: 10 min
ordre: 4
---

Beaucoup de logiciels pour avocats annoncent désormais « leur » intelligence artificielle : un assistant maison,
compris dans l’abonnement, branché une fois pour toutes sur un modèle choisi par l’éditeur. alex-app.fr a fait
l’inverse. Nous ne vendons pas d’intelligence artificielle. **Vous apportez votre agent** : le modèle de votre
choix, chez le fournisseur de votre choix, avec la clé d’accès du cabinet. alex-app.fr prépare le travail et pose
les garde-fous ; l’intelligence, c’est vous qui la choisissez.

Ce n’est pas une économie de moyens. C’est un choix, et voici pourquoi.

## Un agent, un modèle : de quoi parle-t-on ?

Deux pièces font un assistant.

Le **modèle** est le cerveau : c’est lui qui comprend la question et rédige la réponse. Mistral Large 4, Claude,
GPT sont des modèles. Ils tournent chez leur fournisseur, qui vous les loue à l’usage ou par abonnement.

L’**agent** est le collaborateur qui met ce cerveau au travail sur vos fichiers. Il ouvre une note, suit un lien
vers une pièce, interroge Légifrance, écrit un projet de conclusions dans le bac à sable. Il obéit aux règles du
cabinet et aux interdictions posées par alex-app.fr.

Dans Obsidian, alex-app.fr vous fournit l’**interface de travail avec l’assistant d’intelligence artificielle** :
le volet où vous lui parlez, où il vous montre ce qu’il lit et ce qu’il écrit, et où il vous demande votre accord.
Elle est déjà installée et réglée dans le coffre de départ. Derrière cette interface, c’est vous qui branchez le
modèle :

- par défaut, et c’est notre recommandation, **Mistral Large 4**, avec la clé d’accès du cabinet ;
- ou tout autre fournisseur compatible, y compris un hébergeur européen de votre choix ;
- ou encore **Claude**, d’Anthropic, avec votre compte Claude.

Quel que soit votre choix, alex-app.fr écrit les règles qui cantonnent l’agent au bac à sable anonymisé : la
lecture des vrais dossiers lui est refusée.

## Ne pas enchaîner le cabinet à une seule IA

Souvenez-vous du **Minitel**. Pendant vingt ans, il a rendu de vrais services : l’annuaire, les horaires de
train, la consultation de son compte en banque. Mais chaque service passait par un réseau unique, tenu par un
seul opérateur, qui fixait les tarifs et décidait de ce qui pouvait exister. Le Minitel n’a pas été battu par un
meilleur Minitel : il a été battu par **Internet**, un réseau ouvert où n’importe quel ordinateur peut parler à
n’importe quel autre.

Un logiciel de cabinet soudé à une seule IA, c’est un Minitel. Le jour où un meilleur modèle paraît, et il en
paraît un tous les quelques mois, vous attendez que votre éditeur veuille bien en changer. Le jour où le
fournisseur augmente ses prix, modifie ses conditions ou disparaît, votre outil de travail le suit.

Ce qu’il faut au cabinet, c’est un **Internet des IA** : des dossiers rangés dans un format ouvert, des outils
qui parlent une langue commune, et la liberté de brancher l’agent de son choix. C’est la logique de tout ce que
nous construisons :

- vos dossiers sont des **fichiers texte** dans un coffre Obsidian, que n’importe quel agent sait lire (voir
  [Qu’est-ce qu’Obsidian ?](/ressources/qu-est-ce-qu-obsidian)) ;
- les règles du cabinet sont écrites dans un fichier ordinaire, `AGENTS.md`, que lisent les principaux agents du
  marché ;
- l’accès au droit français, Légifrance et Judilibre, passe par un **serveur MCP**, une prise standard, ouverte
  à tous, que comprennent la plupart des assistants : Le Chat de Mistral, Claude, ChatGPT et bien d’autres (voir
  [Qu’est-ce qu’un serveur MCP ?](/ressources/qu-est-ce-qu-un-serveur-mcp)).

Changer de modèle se fait dans les réglages, en quelques minutes, sans changer de logiciel, ni de dossiers, ni
d’habitudes.

## Un grand modèle se trompe moins, mais l’héberger soi-même n’est pas raisonnable

La qualité d’un assistant dépend d’abord du modèle qui le fait tourner. Et en la matière, la taille compte.

Un modèle apprend en lisant. Plus il a lu, et plus ses lectures sont variées, moins il reproduit les angles morts
d’un corpus étroit : il a croisé davantage de points de vue, de formulations, de cas particuliers. Un petit
modèle, entraîné à moindres frais sur un ensemble restreint de textes, a des œillères ; il les fait passer pour
des certitudes. Les biais ne disparaissent jamais tout à fait, mais un entraînement large en est le premier
remède.

Le problème est que ces grands modèles sont extraordinairement chers, non seulement à entraîner, mais aussi à
**faire fonctionner**. Prenons celui que nous recommandons : **Mistral Large 4**, le grand modèle de la société
française Mistral AI, dont les poids ont été publiés en octobre 2026. Sur le papier, chacun peut donc
l’installer chez soi. Faisons le calcul.

Selon les chiffres publiés, il compte environ **mille milliards de paramètres**. Pour le faire répondre, il faut
le charger en entier dans la mémoire de processeurs spécialisés, les processeurs graphiques de dernière
génération : de 600 gigaoctets à plus d’un téraoctet selon la version. Concrètement, un serveur équipé de
**huit processeurs Nvidia B200** ou équivalents.

**En achetant le matériel**, les ordres de grandeur, fin 2026, sont les suivants :

| Poste                                                            | Ordre de grandeur                              |
| ---------------------------------------------------------------- | ---------------------------------------------- |
| un serveur à huit processeurs graphiques                         | 400 000 à 500 000 € HT                         |
| un second serveur, pour ne pas tout arrêter à la première panne  | autant                                         |
| l’électricité (plus de 10 kW en continu, refroidissement en sus) | 25 000 à 50 000 € par an et par serveur        |
| l’hébergement en salle sécurisée, la maintenance, les ingénieurs | plusieurs centaines de milliers d’euros par an |
| le renouvellement                                                | tous les trois à quatre ans                    |

**En louant** la même puissance chez un hébergeur, on compte de 3 à 6 € de l’heure par processeur, soit de
25 à 50 € de l’heure pour un serveur complet. Un service qui doit répondre jour et nuit revient ainsi à
**20 000 à 35 000 € par mois**, avant même la redondance, la sécurité et le personnel.

Pour un cabinet, même important, la conclusion s’impose : **héberger soi-même un grand modèle n’est pas
raisonnable**. La dépense se compte en centaines de milliers d’euros, le matériel est dépassé en trois ans, et
il faut une équipe d’ingénieurs pour le faire tourner sans interruption et le protéger. Tout cela pour un
service que les fournisseurs vendent à l’usage, pour quelques euros.

Ce qu’un cabinet peut faire tourner sur ses propres machines, ce sont de **tout petits modèles**, de quelques
milliards de paramètres, qui tiennent dans un ordinateur bien équipé. Ils rendent service pour des tâches
simples et bien bornées : trier un courrier, proposer un titre, repérer une date. Mais ce sont précisément
ceux qui ont les œillères décrites plus haut. Leur confier l’analyse d’un dossier ou la critique de
conclusions, c’est accepter un raisonnement plus court et des erreurs plus fréquentes, sur les sujets où
l’avocat en tolère le moins.

Pour un éditeur qui sert quelques centaines de cabinets, il n’y a que deux issues. Ou bien il répercute ce coût
dans votre abonnement, et l’assistant devient un produit de luxe. Ou bien il se rabat sur un **modèle plus
petit**, moins cher à faire tourner, et vous vend sous son nom un assistant moins capable que celui que vous auriez
pu avoir directement.

En pratique, la seconde voie mène souvent à une troisième. Les limites du petit modèle apparaissent à l’usage :
raisonnements courts, erreurs sur les questions difficiles. L’éditeur se tourne alors vers un grand fournisseur,
Mistral par exemple, et lui confie les demandes que son modèle ne sait pas traiter. Vous utilisez donc, sous sa
marque, **un grand modèle qui n’est pas le sien**, sans toujours le savoir ni savoir lequel. Le service peut être
de qualité, mais il a un double coût. Un coût financier : l’intermédiaire prend sa marge sur un service que vous
auriez pu payer directement. Et un coût en sécurité : vos textes passent par une étape de plus, le système de
l’éditeur, avant d’arriver chez le fournisseur du modèle. Chaque intermédiaire est un endroit de plus où une
erreur de réglage, une fuite ou une intrusion peut se produire, et vous ne savez plus avec certitude où partent
les textes de vos dossiers.

Les fournisseurs de modèles, eux, répartissent ce coût sur des millions d’utilisateurs. Avec la clé d’accès du
cabinet, vous ne payez que ce que vous consommez, au prix de la grande série, et vous profitez du meilleur modèle
du moment, sans rien installer ni entretenir.

## Pourquoi nous recommandons Mistral Large 4

Nous ne l’imposons pas, mais nous le recommandons, pour quatre raisons :

- **C’est l’un des plus grands modèles disponibles.** Il soutient la comparaison avec les meilleurs, et il lit
  et écrit le français avec aisance.
- **C’est un fournisseur européen.** Mistral AI est une société française, soumise au droit de l’Union et au
  règlement général sur la protection des données.
- **Ses poids sont publics.** Le modèle peut être examiné, et d’autres hébergeurs européens peuvent le
  proposer : vous n’êtes pas tenu de passer par son créateur.
- **Il se paie à l’usage.** Pas d’abonnement par avocat : une clé pour le cabinet, et une facture qui suit le
  travail réellement confié à l’assistant.

Les modèles gratuits proposés par défaut par certains agents, dont on ignore souvent qui les fait tourner et ce
qu’il advient des textes envoyés, sont masqués et refusés par alex-app.fr : seuls les fournisseurs que le cabinet a
lui-même ajoutés sont proposés.

## Les mauvais ouvriers ont toujours de mauvais outils

Le proverbe a deux lectures. La première : on ne rejette pas sur l’outil la faute de l’ouvrier. La seconde,
moins citée : le bon ouvrier **choisit ses outils**, et ne laisse personne les choisir à sa place.

Vous ne laisseriez pas l’éditeur de votre logiciel de facturation décider de la maison d’édition de vos codes,
ni de la base de jurisprudence à laquelle vous êtes abonné. Il n’y a pas de raison qu’il décide de l’intelligence
artificielle à laquelle vous confiez la relecture de vos conclusions. Certains cabinets préfèrent un fournisseur
européen, d’autres le modèle le plus performant du moment, d’autres encore un hébergeur qu’ils connaissent et
en qui ils ont confiance. Ce sont des choix d’avocat, pas des choix d’éditeur.

## Ce que nous faisons à la place

Ne pas fournir le modèle nous laisse le temps de faire ce que personne d’autre ne fait pour vous, et qui décide
bien davantage de la qualité du résultat.

**Donner à l’IA accès au droit français.** Un modèle, si grand soit-il, ne connaît pas la version d’un article
en vigueur à la date des faits, ni l’arrêt rendu le mois dernier. Notre serveur juridique, mcp.alex-app.fr, lui
permet d’aller lire Légifrance et Judilibre au lieu d’inventer, et de citer ses sources.

**Préparer ce qu’elle lit.** C’est ce qu’on appelle l’ingénierie de contexte : choisir les bonnes pièces, les
bonnes règles, dans la bonne quantité. Un assistant moyen avec un dossier bien rangé fait mieux qu’un excellent
assistant avec un dossier en vrac. Le rangement du coffre, les propriétés des notes, les règles du cabinet
écrites dans `AGENTS.md` : tout cela sert à ça.

**Anonymiser avant d’envoyer.** L’agent ne travaille que sur une copie du dossier, dans un bac à sable, où les
noms des personnes ont été remplacés par des jetons. Le dictionnaire qui permet de revenir aux vrais noms reste
sur votre ordinateur, chiffré.

**Poser les garde-fous.** Quel que soit le modèle choisi, alex-app.fr écrit dans le coffre
les règles qui lui interdisent de lire les vrais dossiers, et lui demandent votre accord avant d’écrire hors du
bac à sable.

**Faire durer vos données.** Des fichiers dans un format ouvert, une sauvegarde chiffrée dont nous n’avons pas
la clé (voir [Sauvegarder un cabinet sans livrer le secret professionnel](/ressources/sauvegarde-chiffree-secret-professionnel)),
un code public : vos dossiers doivent vous survivre, et nous survivre.

Fabriquer et héberger un grand modèle est un autre métier. D’autres le font mieux que nous ne le ferions
jamais, avec des moyens que nous n’aurons jamais. Nous préférons faire très bien ce qui se trouve autour.

## Pourquoi vos dossiers ne doivent pas vivre chez un éditeur

Il y a une dernière raison, et pour un avocat c’est peut-être la première.

Un logiciel « tout compris », dont l’assistant est fourni par l’éditeur, fonctionne presque toujours de la même
manière : vos dossiers sont stockés sur les serveurs de l’éditeur, et c’est là que son IA vient les lire. Le
secret professionnel, que l’article 66-5 de la loi du 31 décembre 1971 et l’article 2 du Règlement intérieur
national déclarent général, absolu et illimité dans le temps, repose alors sur un prestataire que vous ne
contrôlez pas.

Plusieurs risques s’additionnent :

- **Un seul coffre-fort pour des centaines de cabinets.** Une intrusion chez l’éditeur expose d’un coup les
  dossiers de tous ses clients. C’est précisément ce qui attire les attaquants.
- **Des lois étrangères.** Un prestataire soumis au droit américain peut être contraint, par la loi dite
  _Cloud Act_, de communiquer à ses autorités des données qu’il détient, même hébergées en Europe.
- **Des intermédiaires en cascade.** L’éditeur sous-traite l’hébergement, et souvent l’IA elle-même, à
  d’autres prestataires. Vos données passent par des mains dont vous ignorez parfois jusqu’au nom.
- **La réversibilité.** Le jour où vous voulez partir, récupérer vos dossiers dans un format exploitable est
  rarement aussi simple que promis.

Avec alex-app.fr, rien de tout cela : vos dossiers restent sur votre ordinateur, **aucun de nos serveurs ne les
lit**, et c’est votre poste qui s’adresse directement au fournisseur du modèle que vous avez choisi, en ne lui
envoyant que la copie anonymisée.

Soyons honnêtes : ce que l’agent lit, le fournisseur du modèle le reçoit. Apporter votre agent ne supprime pas
cette réalité ; cela vous laisse **la maîtrise de ce qui part et de qui le reçoit**. Lisez les conditions de votre
fournisseur, en particulier sur la conservation des échanges et leur utilisation pour entraîner ses modèles, et
désactivez cette utilisation lorsque l’option existe. L’anonymisation fait le reste.

## En résumé

| Avec une IA fournie par l’éditeur              | En apportant votre agent                                    |
| ---------------------------------------------- | ----------------------------------------------------------- |
| un seul modèle, choisi pour vous               | le modèle de votre choix, et vous en changez à volonté      |
| souvent un modèle réduit, pour tenir les coûts | les plus grands modèles, payés à l’usage                    |
| un fournisseur que vous ne connaissez pas      | un fournisseur que vous choisissez, européen si vous voulez |
| vos dossiers stockés chez l’éditeur            | vos dossiers sur votre ordinateur                           |
| des données nominatives transmises à l’IA      | une copie anonymisée, et rien d’autre                       |
| un outil qui disparaît avec l’éditeur          | des fichiers ouverts, qui vous appartiennent                |

## Pour commencer

1. Installez le coffre de départ : la marche à suivre est sur la page [Démarrer](/demarrer). L’interface de travail
   avec l’assistant y est déjà, réglée pour Mistral.
2. Créez une clé d’accès pour le cabinet sur [console.mistral.ai](https://console.mistral.ai), puis collez-la dans
   les réglages de l’assistant et choisissez Mistral Large. Pour un autre fournisseur, ou pour Claude, l’étape
   « Assistant IA » de la configuration vous guide pas à pas.
3. Connectez l’agent au droit français, d’un clic, dans les réglages d’alex-app.fr : il pourra lire Légifrance et
   Judilibre grâce à [mcp.alex-app.fr](https://mcp.alex-app.fr).
4. Découvrez comment l’agent travaille sur un dossier anonymisé : [le workflow assistant IA](/assistant-ia).
