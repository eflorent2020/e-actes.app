---
title: 'Accord de traitement des données (DPA)'
slug: accord-de-traitement-des-donnees
description: 'Accord de sous-traitance de données à caractère personnel (article 28 du RGPD) entre le Client et l’éditeur d’alex-app.fr : traitements couverts, obligations du Sous-traitant, mesures de sécurité, sous-traitants ultérieurs (Scaleway, Mistral AI) et sort des données.'
categorie: Sécurité
date: 2026-12-28
lecture: 15 min
ordre: 5
contrat: true
---

## Accord de sous-traitance de données à caractère personnel

_Version du 28 décembre 2026._

Le présent accord de sous-traitance (ci-après « l’Accord » ou « DPA », en référence au terme anglais _Data
Processing Agreement_) fait partie intégrante des conditions d’utilisation des services alex-app.fr conclues entre
l’Éditeur et le Client (ci-après « le Contrat »).

Il a pour objet de définir les conditions dans lesquelles l’Éditeur s’engage à effectuer, pour le compte du Client
et aux seules fins de l’exécution du Contrat, les opérations de Traitement de Données à Caractère Personnel décrites
à l’article 3. Les Parties s’engagent à respecter la Réglementation relative à la protection des données.

Les traitements que l’Éditeur effectue en qualité de responsable de traitement, notamment pour la gestion du compte
et la facturation, ne relèvent pas du présent Accord : ils sont décrits dans sa
[politique de confidentialité](/confidentialite).

## Article 1. Parties

**Le Client** est le cabinet ou l’avocat titulaire d’un compte alex-app.fr. Il agit en qualité de responsable de
traitement au sens de l’article 4, 7) du RGPD.

**L’Éditeur** est Maître Isabelle Rostaing-Tayard, avocat au Barreau de Lyon, exerçant à titre individuel, dont le
cabinet est situé 123 rue Garibaldi, 69006 Lyon, immatriculée sous le numéro SIREN 529 672 735. Il agit en qualité de
sous-traitant au sens de l’article 4, 8) du RGPD.

Le Client et l’Éditeur sont ci-après désignés ensemble « les Parties ».

## Article 2. Définitions

Les termes « Données à Caractère Personnel », « Traitement », « Responsable de traitement », « Sous-traitant »,
« Personne concernée », « Autorité de contrôle » et « Violation de Données à Caractère Personnel » ont la
signification qui leur est donnée par le RGPD. En outre :

- **« RGPD »** désigne le règlement (UE) 2016/679 du 27 avril 2016 ;
- **« Réglementation relative à la protection des données »** désigne le RGPD et la loi n° 78-17 du 6 janvier 1978
  modifiée ;
- **« Services »** désigne les services en ligne d’alex-app.fr décrits à l’article 3 ;
- **« Coffre »** désigne l’ensemble des fichiers du Client gérés par l’application Obsidian et le module alex-app.fr
  sur ses postes ;
- **« Sous-traitant ultérieur »** désigne tout sous-traitant auquel l’Éditeur recourt pour exécuter les Services ;
- **« Métadonnées »** désigne les données techniques d’une opération, à l’exclusion de son contenu.

## Article 3. Traitements faisant l’objet de la sous-traitance

### 3.1. Sauvegarde et synchronisation du Coffre

- **Finalité** : conserver une copie du Coffre et la répartir entre les appareils du Client.
- **Nature du Traitement** : stockage de fichiers chiffrés sur le poste du Client avant leur transmission, au moyen
  de clés que l’Éditeur ne détient pas. L’Éditeur n’a accès ni au contenu des fichiers, ni à leurs noms, ni à leur
  arborescence.
- **Catégories de données** : l’ensemble des données contenues dans le Coffre, susceptibles de relever de toute
  catégorie, y compris des catégories particulières de données et des données relatives aux condamnations pénales et
  aux infractions (articles 9 et 10 du RGPD). Ces données demeurent inintelligibles pour l’Éditeur.
- **Personnes concernées** : clients, parties adverses, témoins, confrères, magistrats et toute personne citée dans un
  dossier.
- **Métadonnées traitées** : nombre de fichiers, taille chiffrée, dates des modifications, nom attribué par le Client
  à chaque appareil.
- **Durée** : le dernier état du Coffre est conservé tant que la sauvegarde est active ; un contenu remplacé ou
  supprimé est conservé trente (30) jours, puis effacé.

La documentation technique de la sauvegarde est publiée sous le titre
[Sauvegarder un cabinet sans livrer le secret](/ressources/sauvegarde-chiffree-secret-professionnel).

### 3.2. Reconnaissance de texte (ocr.alex-app.fr)

- **Finalité** : extraire le texte d’un document (PDF, image, document Word) afin de le rendre lisible et
  consultable.
- **Nature du Traitement** : réception du document, reconnaissance du texte sur les serveurs de l’Éditeur, renvoi du
  résultat. Le moteur de reconnaissance est exploité par l’Éditeur ; le document n’est communiqué à aucun tiers.
- **Catégories de données et personnes concernées** : celles figurant dans le document soumis par le Client.
- **Durée** : le temps de la reconnaissance. Ni le document, ni le texte reconnu, ni un journal des requêtes ne sont
  conservés.

### 3.3. Serveur de recherche juridique (mcp.alex-app.fr)

- **Finalité** : permettre à l’assistant IA du Client de consulter les textes et la jurisprudence (Légifrance,
  Judilibre).
- **Nature du Traitement** : exécution de recherches juridiques portant sur un texte, une décision ou une question de
  droit.
- **Catégories de données** : en principe aucune Donnée à Caractère Personnel issue des dossiers du Client, les
  règles de l’application interdisant à l’assistant d’y transmettre un nom ou un fait de dossier. Une recherche qui
  en contiendrait n’est pas conservée.
- **Durée** : les recherches ne sont pas conservées ; seul le volume d’utilisation du compte est enregistré, aux fins
  d’application du quota.

### 3.4. Assistant IA alex-app.fr (offre avec IA)

- **Finalité** : mettre à la disposition du Client des modèles de langage, au moyen d’une interface compatible avec
  les clients du marché (Copilot pour Obsidian notamment), sans que le Client ait à souscrire un compte auprès d’un
  fournisseur d’intelligence artificielle.
- **Nature du Traitement** : réception des requêtes du Client, transmission au Sous-traitant ultérieur désigné à
  l’article 8 pour exécution par le modèle choisi, retour de la réponse au Client. L’Éditeur ne conserve ni ne
  journalise le contenu des requêtes, des réponses ou des appels d’outils ; l’identifiant transmis au Sous-traitant
  ultérieur est pseudonymisé. Sur le compte de l’Éditeur auprès de Mistral AI, l’hébergement dans l’Union européenne
  et la conservation nulle des requêtes (_zero data retention_) sont activés : Mistral AI ne conserve ni les
  requêtes ni les réponses.
- **Catégories de données** : celles que contiennent les requêtes du Client. L’application est conçue pour que
  l’assistant ne travaille que sur des copies anonymisées des pièces ; il appartient au Client de s’assurer que les
  requêtes qu’il adresse par d’autres moyens respectent la même règle.
- **Personnes concernées** : celles éventuellement citées dans les requêtes.
- **Métadonnées traitées** : date, modèle, zone d’hébergement, nombre de jetons, montant, durée et statut de chaque
  requête, aux fins de facturation et de contrôle de la consommation.
- **Durée** : les Métadonnées sont conservées trois (3) mois glissants ; lorsque le compte est inactif, les trois
  derniers mois sont conservés jusqu’à six (6) mois après la dernière activité, puis supprimés. Les totaux mensuels de
  consommation sont conservés avec le compte.

### 3.5. Traitements exclus du présent Accord

Ne relèvent pas du présent Accord :

- **le Coffre lui-même**, conservé sur les postes du Client. L’anonymisation, le calcul des délais, l’agenda, la
  facturation du cabinet et la conversion des courriels sont exécutés localement, sans communication avec les
  serveurs de l’Éditeur ;
- **le fournisseur d’intelligence artificielle choisi par le Client** lorsque celui-ci utilise sa propre clé
  (Mistral, Anthropic, OpenAI ou autre) : les requêtes sont alors adressées directement à ce fournisseur, sans
  transiter par l’Éditeur, et le Traitement relève du contrat conclu entre le Client et ce fournisseur ;
- **les services publics et la messagerie du Client** (Service-Public.fr, annuaire des entreprises, serveur de
  courrier), appelés directement depuis le poste du Client.

## Article 4. Obligations de l’Éditeur

L’Éditeur s’engage à :

1. traiter les Données à Caractère Personnel exclusivement aux fins de l’exécution des Services et selon les
   instructions documentées du Client, lesquelles résultent de l’utilisation qu’il fait des Services (activation de
   la sauvegarde, soumission d’un document, recherche, requête à l’assistant IA) ;
2. informer sans délai le Client si une instruction lui paraît constituer une violation de la Réglementation relative
   à la protection des données ;
3. ne pas traiter les Données à Caractère Personnel à d’autres fins, ne pas les céder, ne pas les commercialiser et
   ne pas les utiliser pour l’entraînement d’un modèle d’intelligence artificielle ;
4. garantir la confidentialité des Données à Caractère Personnel traitées en vertu du présent Accord ;
5. mettre en œuvre les mesures techniques et organisationnelles décrites à l’article 6 ;
6. assister le Client, dans la mesure des informations dont il dispose, pour la réalisation d’une analyse d’impact
   relative à la protection des données et, le cas échéant, la consultation préalable de l’Autorité de contrôle ;
7. tenir le registre des activités de traitement effectuées pour le compte du Client, conformément à l’article 30,
   paragraphe 2, du RGPD.

## Article 5. Confidentialité

Les personnes autorisées à traiter les Données à Caractère Personnel sont soumises à une obligation de
confidentialité. L’Éditeur, avocat, est en outre tenu au secret professionnel.

S’agissant de la sauvegarde, l’Éditeur ne détient pas les clés de chiffrement et n’est pas en mesure d’accéder au
contenu des données conservées.

## Article 6. Mesures de sécurité

Conformément à l’article 32 du RGPD, l’Éditeur met en œuvre les mesures suivantes :

- chiffrement de bout en bout de la sauvegarde sur le poste du Client, au moyen d’algorithmes standardisés (AES-256,
  courbes elliptiques P-256, HMAC, SHA-256), avec une clé propre à chaque appareil et une phrase de récupération
  détenue par le seul Client ;
- chiffrement TLS de l’ensemble des communications ;
- authentification de chaque appareil par jeton lié à une clé de l’appareil, révocable par le Client depuis son
  compte ; impossibilité pour l’assistant IA d’accéder à la sauvegarde ;
- double authentification obligatoire des administrateurs de la plateforme et re-vérification avant toute action
  sensible ;
- cloisonnement des comptes dans la base de données et dans le stockage ;
- bases de données hébergées sur réseau privé, sans exposition publique ;
- séparation des privilèges : le service en relation avec les postes ne dispose pas du droit d’effacer les
  sauvegardes, cette opération étant réservée à une tâche distincte disposant de ses propres identifiants ;
- clés API de l’assistant IA conservées sous forme d’empreinte uniquement ; clés des fournisseurs chiffrées ;
- absence de conservation du contenu des requêtes adressées à l’assistant IA, y compris dans les journaux
  applicatifs ;
- sauvegarde quotidienne chiffrée du registre de la sauvegarde et test de restauration mensuel ;
- publication du code source sous licence GPL-3.0, permettant la vérification des mesures décrites.

## Article 7. Droits des personnes concernées

L’Éditeur assiste le Client, dans la mesure des informations dont il dispose, pour répondre aux demandes d’exercice
des droits des Personnes concernées. Les données des dossiers étant conservées et organisées sur les postes du
Client, ces demandes sont en principe traitées par le Client sur ses postes ; la sauvegarde reproduit les
modifications et suppressions qui y sont effectuées.

## Article 8. Sous-traitants ultérieurs

8.1. Le Client autorise l’Éditeur à recourir aux Sous-traitants ultérieurs suivants :

| Sous-traitant ultérieur                                                                     | Traitement confié                                                                                                                                                                 | Localisation                                   |
| ------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------- |
| **Scaleway SAS**, 8 rue de la Ville-l’Évêque, 75008 Paris, RCS Paris 433 115 904            | Hébergement des serveurs, de la base de données et du stockage de la sauvegarde ; exécution de la reconnaissance de texte, du serveur de recherche juridique et de l’assistant IA | France (Union européenne)                      |
| **Mistral AI SAS**, 15 rue des Halles, 75001 Paris, immatriculée sous le numéro 952 418 325 | Exécution des requêtes de l’assistant IA par les modèles Mistral (article 3.4), sur l’infrastructure de Mistral AI                                                                | Union européenne (hébergement européen activé) |

8.2. **Scaleway** est une société de droit français, soumise au droit de l’Union. Elle est certifiée ISO/IEC 27001
et hébergeur de données de santé (HDS). Ses obligations envers l’Éditeur sont fixées par son propre accord de
traitement :

- [Accord de sous-traitance de Scaleway (PDF)](https://www-uploads.scaleway.com/DPA_2024_FR_0230ccdb42.pdf)
- [Trust Center de Scaleway](https://security.scaleway.com/)

8.3. **Mistral AI** est une société de droit français. Ses obligations envers l’Éditeur sont fixées par son accord de
traitement et ses conditions commerciales, aux termes desquels les données transmises par l’intermédiaire de son API
ne sont pas utilisées pour l’entraînement de ses modèles. Sur le compte de l’Éditeur, l’hébergement dans l’Union
européenne et la conservation nulle (_zero data retention_) sont activés : les requêtes sont traitées dans l’Union
européenne et ne sont conservées ni à des fins de détection des abus ni à aucune autre fin. Mistral AI recourt à ses
propres sous-traitants ultérieurs, dont elle publie la liste :

- [Accord de traitement des données de Mistral AI](https://legal.mistral.ai/terms/data-processing-addendum)
- [Sous-traitants ultérieurs de Mistral AI](https://trust.mistral.ai/subprocessors)

8.4. Les certificats TLS sont délivrés par Let’s Encrypt, qui ne reçoit aucune donnée des dossiers du Client.

8.5. L’Éditeur informe le Client par courrier électronique, au moins trente (30) jours à l’avance, de tout ajout ou
remplacement d’un Sous-traitant ultérieur. Le Client peut s’y opposer par écrit ; si l’opposition fait obstacle à
la fourniture d’un Service, le Client peut résilier ce Service sans frais. L’Éditeur impose à tout Sous-traitant
ultérieur, par contrat, des obligations équivalentes à celles du présent Accord et demeure responsable envers le
Client de leur exécution.

## Article 9. Transferts hors de l’Union européenne

Les Données à Caractère Personnel traitées par l’Éditeur et par Scaleway en vertu du présent Accord sont hébergées en
France. Les requêtes de l’assistant IA sont traitées par Mistral AI dans l’Union européenne, l’hébergement européen
étant activé sur le compte de l’Éditeur. Les transferts qui seraient néanmoins réalisés par Mistral AI vers des pays
tiers sont encadrés par les garanties prévues à l’article 46 du
RGPD, notamment les clauses contractuelles types de la Commission européenne, dans les conditions de son accord de
traitement.

## Article 10. Violation de Données à Caractère Personnel

10.1. L’Éditeur notifie au Client toute Violation de Données à Caractère Personnel affectant les données traitées en
vertu du présent Accord dans les meilleurs délais et au plus tard quarante-huit (48) heures après en avoir pris
connaissance, par courrier électronique.

10.2. La notification précise, dans la mesure des informations disponibles, la nature de la violation, les
catégories et le nombre approximatif de personnes et d’enregistrements concernés, ses conséquences probables et les
mesures prises ou envisagées pour y remédier.

10.3. Ce délai permet au Client de notifier l’Autorité de contrôle dans les soixante-douze (72) heures prévues par
l’article 33 du RGPD. S’agissant de la sauvegarde, les données chiffrées dont la clé n’a pas été compromise sont
inintelligibles ; la communication aux Personnes concernées n’est alors pas requise (article 34, paragraphe 3, a) du
RGPD).

## Article 11. Contrôle et audits

11.1. L’Éditeur met à la disposition du Client les informations nécessaires pour démontrer le respect des
obligations prévues au présent Accord. Le code source des Services et la documentation technique de la sauvegarde
sont publics.

11.2. Le Client peut faire réaliser, à ses frais, un audit par un auditeur indépendant tenu au secret
professionnel, moyennant un préavis raisonnable et dans des conditions ne compromettant ni la sécurité des Services
ni la confidentialité des données des autres clients.

## Article 12. Fin des Services

12.1. Le Client peut à tout moment mettre fin à la sauvegarde ou supprimer son compte depuis le site. La suppression
du compte est confirmée par un lien adressé par courrier électronique ; elle prend effet immédiatement et emporte
l’effacement des données du compte dans la base et dans le stockage, ce dont le Client est informé par courrier
électronique.

12.2. Les données du Coffre demeurant sur les postes du Client, en clair et dans un format ouvert, aucune restitution
n’est nécessaire ; la sauvegarde n’en constitue qu’une copie chiffrée.

12.3. Les sauvegardes de la base de l’Éditeur antérieures à la suppression ne contiennent pas le contenu du Coffre ;
les données qui y figurent sont chiffrées et effacées au fil de leur rotation, dans un délai maximal de douze (12)
mois. Un compte supprimé n’est jamais restauré.

12.4. Sont conservées, dans les limites prévues par la loi, les données que l’Éditeur est tenu de garder en sa
qualité de responsable de traitement, notamment les factures émises.

## Article 13. Durée et modifications

13.1. Le présent Accord s’applique dès l’activation de l’un des Services décrits à l’article 3 et pour toute la durée
de leur utilisation.

13.2. Toute modification substantielle du présent Accord est notifiée au Client par courrier électronique trente
(30) jours avant son entrée en vigueur. La version en vigueur est celle publiée sur la présente page. Un exemplaire
signé peut être obtenu sur demande.

## Article 14. Stipulations diverses

14.1. Le présent Accord est régi par le droit français.

14.2. En cas de contradiction entre le présent Accord et les autres stipulations du Contrat, le présent Accord prévaut
pour ce qui concerne le Traitement des Données à Caractère Personnel.

## Article 15. Contact

- Protection des données, demande d’exemplaire signé, exercice des droits :
  [dpo@alex-app.fr](mailto:dpo@alex-app.fr)
- Politique de confidentialité de l’Éditeur : [/confidentialite](/confidentialite)
