---
title: 'Qu’est-ce que la licence AGPLv3 ?'
slug: qu-est-ce-que-la-licence-agplv3
description: 'Le logiciel libre, de Richard Stallman au droit français : histoire, clauses et jurisprudence de la licence AGPLv3 du code d’alex-app.fr, pensée pour les services en ligne.'
categorie: Nos choix
date: 2027-01-02
lecture: 14 min
ordre: 6
---

L’AGPLv3 est une licence de logiciel.

Dit ainsi, c’est un document juridique parmi d’autres, une quinzaine de pages en anglais qui accompagnent un
programme. Mais ce texte renverse la logique habituelle du droit d’auteur : il ne sert pas à interdire la
copie, il l’organise, et il s’assure qu’elle restera possible pour tous — y compris pour celui qui n’utilise
le logiciel qu’à travers un service en ligne. Pour un juriste, c’est un objet singulier : un contrat dont
l’objet est de protéger une liberté plutôt qu’une exclusivité. C’est aussi la licence sous laquelle nous
publions le [code d’alex-app.fr](/licence).

## Une histoire : une imprimante au MIT

À la fin des années 1970, **Richard Stallman** est programmeur au laboratoire d’intelligence artificielle du
MIT. Le laboratoire reçoit une imprimante laser Xerox qui se bloque souvent. Sur l’ancienne machine, Stallman
avait modifié le pilote pour prévenir les utilisateurs en cas de bourrage ; cette fois, il n’a pas le code
source. Un chercheur d’une autre université l’a, mais il a signé un accord de confidentialité et refuse de le
partager.

Pour Stallman, le choc est moral plus que technique. La culture des débuts de l’informatique, où l’on
partageait le code comme on partage une recette, est en train de disparaître sous les accords de
confidentialité et les licences propriétaires.

Le 27 septembre 1983, il annonce le projet **GNU** (« GNU’s Not Unix »), un système d’exploitation
entièrement libre. En 1985, il publie le _Manifeste GNU_ et crée la **Free Software Foundation** (FSF). Il
lui manque encore un outil juridique pour que ce travail ne soit pas récupéré, puis refermé, par d’autres.

## Une idée : les quatre libertés

Pour la FSF, un logiciel est **libre** s’il garantit à son utilisateur quatre libertés :

0. **Exécuter** le programme, pour tous les usages.
1. **Étudier** son fonctionnement et le modifier, ce qui suppose l’accès au code source.
2. **Redistribuer** des copies.
3. **Distribuer** des versions modifiées.

La numérotation à partir de zéro est un clin d’œil d’informaticien. Le contresens fréquent porte sur le mot
anglais _free_ : Stallman le répète depuis quarante ans, il faut l’entendre comme dans _free speech_ (la
liberté d’expression), non comme dans _free beer_ (la bière gratuite). Un logiciel libre n’est pas un
logiciel gratuit, c’est un logiciel qui ne vous enferme pas.

## Le copyleft : le droit d’auteur retourné contre lui-même

Le plus simple, pour libérer un logiciel, serait de le verser dans le domaine public. Mais n’importe qui
pourrait alors le reprendre, l’améliorer et diffuser le résultat sous une licence fermée : ce qui a été donné
une fois pourrait être confisqué ensuite.

Stallman trouve la parade dans le droit d’auteur lui-même. L’auteur conserve ses droits et s’en sert pour
imposer une seule condition : **quiconque redistribue le logiciel, modifié ou non, doit le faire aux mêmes
conditions**. C’est le **copyleft**. Le mot vient d’un autocollant que l’informaticien Don Hopkins avait
envoyé à Stallman : « Copyleft — all rights reversed ».

Le copyleft n’est pas une absence de droits, c’est un usage militant du droit. On le dit souvent « viral » ;
ses défenseurs préfèrent parler de **réciprocité** : vous avez reçu librement, vous redonnez librement.

## De la GPL à l’AGPL : cinq dates

L’AGPLv3 descend directement de la GPL, la licence historique du projet GNU. Elle en reprend tout le texte,
augmenté d’une section sur l’usage en réseau.

| Version | Date            | Contexte                                                                                                                          |
| ------- | --------------- | --------------------------------------------------------------------------------------------------------------------------------- |
| GPLv1   | février 1989    | unifie les licences des programmes GNU (Emacs, GCC…)                                                                              |
| GPLv2   | juin 1991       | ajoute la clause « liberté ou mort » : si un jugement ou un brevet empêche de respecter la licence, il faut renoncer à distribuer |
| AGPLv1  | 2002            | publiée par la société californienne Affero Inc. : fondée sur la GPLv2, elle vise déjà l’usage à travers un réseau                |
| GPLv3   | 29 juin 2007    | répond aux brevets logiciels, aux verrous numériques (DRM) et à la « tivoïsation »                                                |
| AGPLv3  | 19 novembre 2007| reprend la GPLv3 et ajoute la section 13 : le code source doit être proposé aux utilisateurs qui interagissent à travers un réseau |

Entre-temps, en 1991, un étudiant finlandais, **Linus Torvalds**, écrit un noyau qu’il appelle Linux et le
place sous GPLv2 en 1992. Associé aux outils GNU, il complète enfin le système libre dont rêvait Stallman ;
d’où l’appellation « GNU/Linux » à laquelle la FSF tient, une querelle de vocabulaire toujours vivante.

La GPLv3 est le fruit de dix-huit mois de consultation publique, menée par Stallman et **Eben Moglen**,
professeur de droit à Columbia et alors conseil juridique de la FSF. C’est sans doute l’un des rares contrats
dont le texte a été commenté publiquement par des milliers de personnes avant son adoption. L’AGPLv3, publiée
le 19 novembre 2007, prolonge ce travail : même architecture, mêmes clauses, une section de plus.

Une précision qui évite bien des confusions : **il n’existe pas d’AGPLv2**. La licence Affero est née en 2002
(v1, fondée sur la GPLv2, à l’initiative de la société Affero Inc.) ; la FSF a ensuite publié l’AGPLv3 en 2007
sur la base de la GPLv3. Entre les deux, rien.

## Ce que l’AGPLv3 reprend de la GPLv3

### La tivoïsation : la liberté dans les faits

TiVo, un magnétoscope numérique américain, fonctionnait sous Linux. Le fabricant publiait bien le code
source, comme la GPLv2 l’y obligeait, mais l’appareil refusait d’exécuter toute version modifiée. La liberté
existait sur le papier, pas dans les faits.

L’AGPLv3 (section 6), comme la GPLv3, impose donc de fournir, pour les produits destinés aux consommateurs,
les **informations d’installation** : les clés et procédures nécessaires pour faire tourner une version
modifiée sur l’appareil.

### Les brevets : une licence explicite

Chaque contributeur accorde aux utilisateurs une licence sur les brevets qui couvrent sa contribution
(section 11). Le texte répond aussi à l’accord Microsoft–Novell de 2006, par lequel Microsoft promettait de
ne pas poursuivre les seuls clients de Novell : ce type d’accord discriminatoire devient incompatible avec la
licence.

### Les verrous numériques neutralisés

Un logiciel sous AGPLv3 ne peut pas être regardé comme une « mesure technique de protection efficace » au sens
des lois anti-contournement : le DMCA américain, la directive européenne de 2001 et, en France, la loi
DADVSI (section 3). On ne peut pas se servir d’un logiciel libre pour verrouiller, puis poursuivre celui qui
déverrouille.

### Une résiliation qui laisse une chance

Sous la GPLv2, toute violation met fin automatiquement à la licence. La GPLv3, puis l’AGPLv3 (section 8),
prévoient une **régularisation** : les droits sont rétablis si la violation cesse, définitivement si le
titulaire ne réagit pas dans les soixante jours, ou si la violation, signalée pour la première fois, est
corrigée dans les trente jours. Le texte recherche la mise en conformité plutôt que la sanction.

### Un vocabulaire pensé pour tous les droits

La GPLv2 parlait de « distribution », notion du droit américain. La GPLv3 forge ses propres termes :
**propager** (_propagate_) et **transmettre** (_convey_), pour produire les mêmes effets quel que soit le
droit national applicable. L’AGPLv3 les conserve à l’identique.

### Des compatibilités élargies

L’AGPLv3 est compatible avec la licence Apache 2.0, ce que n’était pas la GPLv2, et admet des **permissions
additionnelles** (section 7) qui permettent d’assembler des briques sous des licences voisines.

## La faille du SaaS : ce que l’AGPL change

> La GPLv3 ne s’applique qu’à la transmission du logiciel. Un service en ligne qui fait tourner un logiciel
> GPL modifié sur ses propres serveurs n’est tenu à rien : il ne remet aucune copie à ses utilisateurs.

Cette « faille du SaaS » (_Software as a Service_) est la raison d’être de l’AGPL. Un hébergeur peut prendre
un programme GPL, le modifier profondément, l’exploiter commercialement derrière une interface web : ses
utilisateurs ne reçoivent jamais de copie, donc jamais de droit d’accès au code source. La liberté des
utilisateurs du service n’est pas protégée.

La section 13 de l’AGPLv3 comble cette faille. Si vous modifiez le programme, votre version modifiée doit
**offrir de manière visible** à tous les utilisateurs qui interagissent avec elle à travers un réseau la
possibilité de recevoir le **code source correspondant** — gratuitement, depuis un serveur, par des moyens
usuels de copie logicielle. En pratique, un lien « code source » dans l’interface du service suffit ; encore
faut-il qu’il mène au code de la version réellement exploitée, modifications comprises.

La même section 13 organise la **combinaison avec la GPLv3** : un code sous GPLv3 et un code sous AGPLv3
peuvent être assemblés en une seule œuvre. La partie GPL reste sous GPL, mais la clause réseau de l’AGPL
s’applique à la combinaison tout entière. C’est la passerelle officielle entre les deux licences ; en sens
inverse, du code GPLv2 seule reste incompatible.

## Ce que l’AGPLv3 ne fait pas

D’abord, elle n’oblige pas à publier vos modifications tant que vous les gardez pour vous. L’obligation naît
quand vous transmettez le logiciel à un tiers — ou, nouveauté de l’AGPL, quand vous laissez des utilisateurs
interagir à distance avec votre version modifiée. Un usage purement interne, sans service ouvert à des
utilisateurs, ne déclenche en principe aucune publication ; la frontière mérite d’être vérifiée au cas par
cas.

Ensuite, elle ne s’étend pas à tout ce qui touche le programme de près ou de loin. Vos données, vos
documents, vos autres programmes simplement juxtaposés sur le même serveur ne deviennent pas libres : la
licence vise l’œuvre dérivée, pas le voisinage.

Enfin, Linux est toujours sous GPLv2 seule : Linus Torvalds a refusé la version 3, qu’il jugeait trop
politique sur la question des verrous numériques. La GPL n’a jamais fait l’unanimité, même parmi ses
utilisateurs les plus célèbres ; l’AGPL, plus exigeante encore pour les hébergeurs, a ses propres
détracteurs — certains grands projets l’ont quittée pour des licences « source disponible » non libres.

## Devant les juges : ce qu’en dit le droit

L’AGPLv3 partage avec la GPL la même architecture juridique : la jurisprudence rendue sur la GPL éclaire
directement son régime. Les décisions spécifiquement rendues sur l’AGPL sont encore rares ; c’est le contentieux
GPL qui a fixé les principes.

### En droit français : une licence de droit d’auteur

En France, un logiciel est une œuvre protégée par le Code de la propriété intellectuelle. L’AGPL, comme la
GPL, est donc un **contrat de licence** : l’auteur autorise certains usages, sous conditions. Depuis la loi
DADVSI de 2006, l’article L. 122-7-1 du CPI le confirme : « l’auteur est libre de mettre ses œuvres
gratuitement à la disposition du public », sous réserve des droits des éventuels coauteurs et des tiers.

Une question a longtemps divisé : celui qui viole une licence copyleft commet-il une **faute contractuelle**
ou une **contrefaçon** ? L’enjeu est concret : la contrefaçon ouvre la saisie-contrefaçon et un régime
d’indemnisation plus favorable.

- **CJUE, 18 décembre 2019, _IT Development c/ Free Mobile_ (C-666/18)** : la violation d’une clause d’une
  licence de logiciel est une atteinte aux droits de propriété intellectuelle au sens de la directive
  2004/48 ; le titulaire doit bénéficier des garanties qu’elle prévoit, quel que soit le régime de
  responsabilité retenu par le droit national.
- **Affaire _Entr’ouvert c/ Orange_** : Orange avait intégré la bibliothèque Lasso, sous GPLv2, dans une
  solution fournie à l’État sans en respecter les conditions. Les juges du fond avaient d’abord écarté
  l’action en contrefaçon ; la Cour de cassation a censuré cette analyse le 5 octobre 2022, dans le sillage
  de la CJUE. Sur renvoi, la **cour d’appel de Paris (14 février 2024)** a retenu la contrefaçon et condamné
  Orange à environ 650 000 €, au titre du préjudice économique et du préjudice moral.
- Dès le **16 septembre 2009 (_Edu4 c/ AFPA_)**, la cour d’appel de Paris avait sanctionné un prestataire qui
  avait livré un logiciel dérivé d’un programme sous GPL sans son code source et en retirant les mentions de
  droit d’auteur.

Le message est désormais clair : ne pas respecter la GPL ou l’AGPL, c’est utiliser le logiciel sans
autorisation, donc commettre une contrefaçon.

### Ailleurs dans le monde

- **Allemagne, 2004 (_Welte c/ Sitecom_, tribunal de Munich)** : première décision européenne qui reconnaît
  la validité et la force obligatoire de la GPL.
- **États-Unis, 2008 (_Jacobsen v. Katzer_)** : les conditions d’une licence libre sont des conditions du
  droit d’auteur, dont la violation ouvre l’action en contrefaçon.
- **États-Unis, 2017 (_Artifex v. Hancom_)** : la GPL peut aussi être invoquée comme un contrat.
- **États-Unis, action intentée en 2021 (_Software Freedom Conservancy v. Vizio_)** : l’association soutient
  que tout acheteur d’un téléviseur peut exiger le code source, en tant que tiers bénéficiaire de la licence.
  Si cette thèse prospère, ce ne sont plus seulement les auteurs, mais les utilisateurs, qui pourront faire
  respecter la GPL.

### Les questions du praticien français

- **La langue.** Seule la version anglaise fait foi ; la FSF ne reconnaît officiellement aucune traduction.
  Face à un consommateur, l’exigence d’une rédaction en français issue de la loi Toubon peut poser question.
- **Les exclusions de garantie.** Les sections 15 et 16 écartent toute garantie et toute responsabilité
  « dans la mesure permise par la loi ». En droit français, ces clauses ont leurs limites : elles ne couvrent
  ni le dol ni la faute lourde et, face à un consommateur, la garantie des vices cachés ne peut être écartée.
  La section 17 demande d’ailleurs au juge d’appliquer le droit local qui se rapproche le plus d’une
  renonciation totale.
- **Une alternative de droit français.** La licence **CeCILL**, créée en 2004 par le CEA, le CNRS et
  l’Inria, est rédigée en français, conforme au droit français et compatible avec la GNU GPL ; son texte ne
  vise pas expressément l’AGPL, prudence donc avant tout assemblage. L’Union européenne a sa propre licence,
  l’**EUPL**, dont la version 1.2 est compatible notamment avec la GPLv3 et l’AGPLv3.
- **« Ou toute version ultérieure ».** Beaucoup de projets se déclarent sous « AGPLv3 ou ultérieure » :
  l’utilisateur peut alors choisir la version qui lui convient. alex-app.fr a choisi la version 3 seule
  (AGPL-3.0-only), sans clause « or later ». À vérifier projet par projet avant toute analyse.

## Richard Stallman, figure clivante

On ne peut parler de l’AGPL sans parler de l’auteur de la GPL dont elle descend. Stallman ne transige sur
rien : il refuse le terme « open source », trop pragmatique à ses yeux, et se tient à l’écart du logiciel
propriétaire. Il a aussi été au cœur de controverses : en 2019, des propos tenus dans le contexte de
l’affaire Epstein l’ont conduit à quitter la présidence de la FSF et le MIT ; son retour au conseil
d’administration de la FSF, en 2021, a suscité une lettre ouverte signée par des milliers de développeurs, et
une contre-lettre presque aussi signée. L’homme divise ; l’œuvre juridique demeure.

Une autre figure mérite d’être rappelée : **Eben Moglen**, qui a traduit les intuitions de Stallman en
clauses solides et fondé le Software Freedom Law Center. La GPLv3, et l’AGPLv3 avec elle, lui doivent
beaucoup de sa rigueur.

## Pourquoi alex-app.fr est sous AGPLv3

Un cabinet confie à un logiciel ses dossiers et le secret de ses clients. Il doit pouvoir vérifier ce que ce
logiciel fait de ses fichiers, le faire auditer, et ne pas dépendre de la survie de son éditeur.

alex-app.fr n’est pas seulement un module Obsidian installé sur vos postes : c’est aussi un ensemble de
services en ligne — des microservices qui traitent vos actes, recherchent le droit et lisent vos pièces. Sous
GPLv3, ces services auraient pu faire tourner des versions modifiées du code sans jamais en montrer la
source : aucune copie n’est remise à l’utilisateur, aucune obligation ne naissait. C’est exactement la faille
du SaaS.

Depuis janvier 2027, l’ensemble du code — module Obsidian comme services — est donc publié sous **AGPLv3**
(AGPL-3.0-only) : vous pouvez le lire, le faire relire et le modifier ; toute version redistribuée devra
rester aussi ouverte, et toute version modifiée exploitée en service devra proposer son code source à ses
utilisateurs. Le texte intégral de la licence est sur la page [Licence](/licence).

## Le vocabulaire en un coup d’œil

| Terme              | Ce que c’est                                                                                       |
| ------------------ | -------------------------------------------------------------------------------------------------- |
| Logiciel libre     | un logiciel qui garantit les quatre libertés (exécuter, étudier, redistribuer, modifier)           |
| Open source        | mouvement lancé en 1998, proche dans les faits, qui met en avant l’efficacité plutôt que l’éthique |
| Code source        | la version d’un programme lisible par un humain                                                    |
| Copyleft           | l’obligation de redistribuer aux mêmes conditions                                                  |
| Licence permissive | une licence sans copyleft (MIT, BSD, Apache) : le code peut être refermé                           |
| Œuvre dérivée      | un logiciel modifié ou intégrant du code AGPL, soumis à la licence                                 |
| Tivoïsation        | publier le code tout en empêchant d’installer des versions modifiées                               |
| Faille du SaaS     | l’absence d’obligation de source quand un logiciel GPL modifié n’est exploité qu’en service        |
| Section 13         | la clause de l’AGPLv3 qui impose de proposer le code source aux utilisateurs du réseau             |
| Transmettre        | remettre une copie à un tiers : l’un des deux faits qui déclenchent les obligations                |
| CeCILL             | une licence libre de droit français, compatible avec la GNU GPL                                    |

## Pour commencer

1. **Faites l’inventaire** des composants libres des logiciels que votre client développe ou utilise, avec
   leur licence ; des outils d’analyse de composition logicielle le font automatiquement.
2. **Repérez les transmissions et les services** : livrer à un client, embarquer dans un appareil, publier —
   mais aussi exploiter en ligne une version modifiée. Avec l’AGPL, le service en ligne déclenche des
   obligations même sans remise de copie ; un usage purement interne n’en crée en principe aucune.
3. **Vérifiez les compatibilités** : du code GPLv2 seule et du code AGPLv3 ne peuvent pas être assemblés ; du
   code Apache 2.0 et du code AGPLv3, si. GPLv3 et AGPLv3 peuvent être combinées grâce à leur section 13
   respective, mais la clause réseau de l’AGPL s’applique alors à l’ensemble.
4. **Lisez le texte** sur [gnu.org](https://www.gnu.org/licenses/agpl-3.0.html) ou sur notre page
   [Licence](/licence). Il est long, mais étonnamment clair.
