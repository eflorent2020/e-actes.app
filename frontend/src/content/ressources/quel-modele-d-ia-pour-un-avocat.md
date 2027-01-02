---
title: 'Quel modèle d’IA pour un avocat ?'
slug: quel-modele-d-ia-pour-un-avocat
description: 'Les quatre modèles de notre assistant face aux bancs d’essai juridiques, comparés à Claude et ChatGPT, et pourquoi envisager aussi Claude avec votre propre compte.'
categorie: Nos choix
date: 2027-01-01
lecture: 10 min
ordre: 8
---

L’assistant d’alex-app.fr propose quatre modèles de langage, tous exécutés par **Mistral AI dans l’Union
européenne**. Lequel choisir pour travailler un dossier ? Plutôt que de vous répondre par une impression, nous
avons regardé ce que mesurent les bancs d’essai juridiques publics, nous les avons mis en regard de Claude
et de ChatGPT, et nous y ajoutons ce que nous constatons nous-mêmes en travaillant avec l’assistant.

## En bref

- **Aujourd’hui, les modèles de pointe comme Claude font mieux.** C’est ce que nous constatons à l’usage, et
  c’est ce que montrent les tests de recherche juridique. Nous vous recommandons donc d’**envisager aussi
  Claude**, avec le compte du cabinet (« apportez votre propre IA ») : nous ne le proposons pas par notre serveur,
  pour ne pas endosser la responsabilité d’un service dont nous ne fixons pas les conditions.
- **Pour l’usage courant : Mistral 5 Flash.** Sur l’indice juridique de
  référence, il se situe à un point et demi des meilleurs modèles de Claude et de ChatGPT, pour un coût environ
  **trente fois moindre**.
- **Pour une recherche approfondie : GLM 5.4.** C’est le meilleur des quatre en recherche juridique, mais il
  coûte environ sept fois plus cher que Mistral 5 Flash.
- **Aucun test public ne porte sur le droit français.** Les chiffres ci-dessous mesurent le droit américain. Ils
  classent les modèles entre eux ; ils ne dispensent pas de vérifier chaque source.
- **Ce classement changera.** Un nouveau modèle paraît tous les quelques mois. Nous mettrons cette page à jour, et
  l’assistant vous permet de changer de modèle à tout moment.

## Ce qu’est un banc d’essai

Un **banc d’essai** (_benchmark_) est une épreuve standardisée : les mêmes questions sont posées à chaque modèle,
et les réponses sont notées selon la même grille. C’est l’équivalent d’un examen commun, corrigé par le même jury.

Nous retenons les épreuves de **Vals AI**, une société indépendante des éditeurs de modèles, qui publie ses
méthodes et met à jour ses classements à chaque nouvelle version. Trois de ses épreuves concernent le droit :

| Épreuve                  | Ce qu’elle mesure                                                                                                               |
| ------------------------ | ------------------------------------------------------------------------------------------------------------------------------- |
| **Vals Legal Index**     | une note d’ensemble : recherche et rédaction juridiques, dans les domaines de la pratique, pondérés selon leur poids économique |
| **Legal Research Bench** | la recherche autonome : le modèle cherche la jurisprudence, lit les documents et rend une réponse, notée point par point        |
| **LegalBench**           | le raisonnement juridique : repérer la question de droit, rappeler la règle, l’appliquer aux faits, interpréter un texte        |

> Ces trois épreuves portent sur le **droit américain**, en anglais. Aucun banc d’essai indépendant et publié
> n’évalue aujourd’hui les modèles en droit français. Les résultats disent quel modèle raisonne le mieux en
> droit ; ils ne disent pas s’il connaît l’article 641 du code de procédure civile.

## Les quatre modèles de l’assistant

| Modèle                  | Conçu par           | Exécuté par                  | Coût d’une épreuve\* |
| ----------------------- | ------------------- | ---------------------------- | -------------------- |
| **Mistral 5 Flash**     | Mistral AI (France) | Mistral AI, Union européenne | 0,62 $               |
| **DeepSeek V4.1 Flash** | DeepSeek (Chine)    | Mistral AI, Union européenne | 0,59 $               |
| **GLM 5.4**             | Z.ai (Chine)        | Mistral AI, Union européenne | 4,42 $               |
| **Mistral Large 4**     | Mistral AI (France) | Mistral AI, Union européenne | 0,77 $               |

\* Coût moyen d’une question du Vals Legal Index, mesuré par Vals AI : un repère pour comparer les prix entre
eux, pas un tarif.

DeepSeek V4.1 Flash et GLM 5.4 sont conçus par des laboratoires chinois, mais ils sont **exécutés par Mistral
AI, sur son infrastructure européenne**, comme les modèles de Mistral. C’est l’hébergement qui détermine où
vos requêtes sont traitées, non la nationalité du concepteur.

## Les résultats

### La note d’ensemble : Vals Legal Index

| Rang | Modèle                  | Score   | Coût d’une épreuve |
| ---- | ----------------------- | ------- | ------------------ |
| 1    | Astra for Law           | 81,06 % | 23,23 $            |
| 13   | GPT-6.3 Astra (ChatGPT) | 75,46 % | 16,43 $            |
| 14   | Claude Opus 5.5         | 75,36 % | 19,89 $            |
| 19   | **GLM 5.4**             | 74,71 % | 4,42 $             |
| 20   | **DeepSeek V4.1 Flash** | 74,14 % | 0,59 $             |
| 23   | **Mistral 5 Flash**     | 73,84 % | 0,62 $             |
| 39   | **Mistral Large 4**     | 70,36 % | 0,77 $             |

Classement sur 53 modèles, mis à jour le 31 décembre 2026. Astra for Law est un modèle spécialisé en droit.

### La recherche juridique : Legal Research Bench

| Rang | Modèle                  | Score   | Coût d’une épreuve |
| ---- | ----------------------- | ------- | ------------------ |
| 1    | Astra for Law           | 66,83 % | 23,45 $            |
| 7    | Claude Opus 5           | 61,06 % | 6,59 $             |
| 12   | GPT-6.3 Astra (ChatGPT) | 58,17 % | 21,64 $            |
| 19   | **GLM 5.4**             | 53,37 % | 1,99 $             |
| 27   | **DeepSeek V4.1 Flash** | 50,96 % | 0,68 $             |
| 30   | **Mistral 5 Flash**     | 49,52 % | 0,43 $             |
| 44   | **Mistral Large 4**     | 41,35 % | 1,06 $             |

Classement sur 56 modèles, mis à jour le 31 décembre 2026. Le score est la part des questions où **tous** les
points attendus de la réponse sont présents : une épreuve exigeante, où aucun modèle ne dépasse 67 %.

### Le raisonnement juridique : LegalBench

Seul DeepSeek V4.1 Flash y a été évalué parmi nos quatre modèles : **83,28 %**, 58ᵉ sur 154. En tête :
GPT-6.3 Astra (89,12 %) et Claude Fable 5 (88,56 %). Les modèles les plus récents n’y sont pas encore
tous classés.

## Comment lire ces chiffres

**Un écart d’un point n’est pas une différence.** Vals AI indique une marge d’incertitude d’environ 1,8 point
sur la note d’ensemble. Mistral 5 Flash, DeepSeek V4.1 Flash et GLM 5.4 sont donc, en pratique, **à égalité**
sur l’indice ; le choix entre eux se fait sur le coût et sur la recherche.

**Le plus gros n’est pas le meilleur.** Mistral Large 4 arrive dernier des quatre sur les deux épreuves,
derrière le modèle « Flash » du même éditeur, plus récent et moins cher. Vals AI a testé sa version publiée en
accès libre ; la hiérarchie peut évoluer avec une nouvelle version.

**Face à Claude et ChatGPT, l’écart dépend de la tâche.**

| Tâche              | Mistral 5 Flash | Meilleur Claude ou ChatGPT | Écart    | Coût            |
| ------------------ | --------------- | -------------------------- | -------- | --------------- |
| Note d’ensemble    | 73,84 %         | 75,46 %                    | 1,6 pt   | 26 à 32 × moins |
| Recherche autonome | 49,52 %         | 61,06 %                    | 11,5 pts | 15 × moins      |

Pour rédiger, résumer une pièce, préparer un courrier ou reprendre un acte, l’écart est faible. Pour une
recherche longue et autonome, les modèles de pointe de Claude et de ChatGPT gardent une avance nette. GLM 5.4
la réduit à 8 points.

## Ce que les tests ne mesurent pas

- **Le droit français et la langue française.** Les épreuves sont américaines et en anglais.
- **L’exactitude des citations.** Un modèle peut raisonner juste et citer un arrêt qui n’existe pas. C’est
  pourquoi l’assistant d’alex-app.fr interroge **Légifrance** plutôt que sa mémoire, et que les règles du coffre
  lui interdisent d’inventer une jurisprudence.
- **Votre dossier.** Un modèle ne connaît que ce qu’on lui donne à lire : un dossier bien rangé compte autant
  que le choix du modèle (voir [Qu’est-ce qu’Obsidian ?](/ressources/qu-est-ce-qu-obsidian)).

Quel que soit le modèle, la règle reste celle du collaborateur débutant : **relire, vérifier chaque source,
signer soi-même**.

## Notre expérience

Les tests mesurent des questions isolées. Au cabinet, l’assistant fait autre chose : il lit une copie anonymisée du
dossier, cherche les textes dans Légifrance et la jurisprudence dans Judilibre, puis rédige une note ou un courrier.
C’est un travail en plusieurs étapes, qui ressemble davantage à la **recherche autonome** du Legal Research Bench
qu’à une question de cours.

Sur ce travail, notre constat rejoint les chiffres : **pour le moment, les modèles de pointe comme Claude
d’Anthropic sont plus performants**. Ils suivent mieux les règles du coffre, enchaînent mieux les étapes et
s’arrêtent moins en chemin. Les modèles de l’offre avec IA restent de bons outils pour rédiger, résumer ou préparer un
courrier, à un coût bien moindre.

Nous ne proposons pas Claude dans l’offre avec IA, c’est-à-dire par notre propre serveur. Le faire reviendrait à
engager la responsabilité d’alex-app.fr sur un service dont nous ne fixons ni les conditions contractuelles ni les
règles d’hébergement et de conservation des données. Nous préférons que ce choix reste celui du cabinet, pris en
connaissance de cause et sous sa propre responsabilité, avec un contrat conclu directement auprès du fournisseur.

C’est pourquoi nous recommandons d’**envisager aussi Claude**, en travaillant avec le compte du cabinet : c’est le
mode « apportez votre propre IA ». Les requêtes partent alors de votre poste vers Anthropic, sans passer par
alex-app.fr, et le contrat se conclut entre le cabinet et Anthropic. Avant la première requête, vérifiez les
réglages du compte : conservation des échanges, utilisation des données pour l’entraînement, facturation au nom du
cabinet (voir [L’assistant IA : notre solution Mistral, ou votre propre fournisseur](/ressources/apportez-votre-ia)).

Dans les deux cas, l’assistant travaille sur la même copie anonymisée, avec les mêmes garde-fous et le même accès au
droit français.

## Notre recommandation

| Pour…                                                            | Choisissez                            | Où le régler                                                                          |
| ---------------------------------------------------------------- | ------------------------------------- | ------------------------------------------------------------------------------------- |
| le travail le plus exigeant : recherche longue, dossier complexe | **Claude**, avec le compte du cabinet | vos réglages de fournisseur (voir [apportez votre IA](/ressources/apportez-votre-ia)) |
| le travail quotidien : rédaction, synthèse, courriers, actes     | **Mistral 5 Flash**                   | l’assistant, nom `mistral-5-flash`                                                    |
| une recherche approfondie, dans l’offre avec IA                  | **GLM 5.4**                           | l’assistant, nom `zai-glm-5.4`                                                        |

**Claude** est, pour le moment, le plus performant sur le travail de l’assistant. Si le cabinet accepte d’ouvrir
son propre compte et d’en vérifier les réglages, c’est le choix à envisager pour les dossiers qui le demandent.

Dans l’offre avec IA, **Mistral 5 Flash** est notre premier choix. Il est conçu et exécuté par une société française soumise au droit
de l’Union, se classe au niveau des meilleurs de nos quatre modèles, et son coût permet de l’utiliser sans
compter chaque question.

**GLM 5.4** est le second. Il mérite son prix lorsque la question est difficile et que la recherche est longue :
c’est le plus proche de Claude et de ChatGPT sur cette épreuve.

DeepSeek V4.1 Flash est une alternative honorable à Mistral 5 Flash, au même prix. Nous ne recommandons pas
Mistral Large 4 en l’état de ses résultats.

Rien n’oblige à choisir une fois pour toutes : le cabinet peut garder l’offre avec IA pour le quotidien et recourir
à Claude pour les dossiers les plus lourds.

## Un paysage qui change vite

Ces recommandations valent **à la date de cette page**. Les classements changent à chaque nouvelle version, et
l’avance d’aujourd’hui peut se réduire, ou changer de camp, dans quelques mois : un modèle européen peut rejoindre
les meilleurs, un nouvel éditeur peut apparaître, un tarif ou un contrat peut évoluer.

Nous suivrons ces évolutions et mettrons cette page à jour. alex-app.fr est conçu pour que vous puissiez suivre le
mouvement sans rien perdre : le modèle se change dans les réglages de l’assistant, vos dossiers restent des fichiers
ordinaires et les règles du cabinet restent écrites dans le coffre (voir
« Des modèles de pointe interchangeables », dans [L’assistant IA : notre solution Mistral, ou votre propre fournisseur](/ressources/apportez-votre-ia)).

## Sources

Résultats relevés le 1ᵉʳ janvier 2027 ; page mise à jour le 2 janvier 2027. Les classements évoluent à chaque
nouvelle version de modèle.

- Vals AI, [Vals Legal Index](https://www.vals.ai/benchmarks/legal_index), mis à jour le 31 décembre 2026
- Vals AI, [Legal Research Bench](https://www.vals.ai/benchmarks/legal_research), mis à jour le 31 décembre 2026
- Vals AI, [LegalBench](https://www.vals.ai/benchmarks/legal_bench), mis à jour le 20 décembre 2026
- Mistral AI, [tarifs de l’API](https://docs.mistral.ai/inference/pricing) et
  [inférence régionale](https://docs.mistral.ai/inference/regional-inference)
