---
title: 'Sauvegarder un cabinet sans livrer le secret professionnel'
slug: sauvegarde-chiffree-secret-professionnel
description: 'Comment fonctionne la sauvegarde chiffrée d’e-actes.app : les contraintes juridiques, les risques de sécurité que nous avons pris au sérieux, et les choix techniques qui y répondent, sans jargon.'
categorie: Sécurité
date: 2026-12-24
lecture: 16 min
ordre: 3
---

Le coffre Obsidian d’un cabinet contient tout : dossiers, actes, pièces, courriels, agenda, factures. Il vit sur
un ordinateur. Si cet ordinateur est volé, si son disque lâche, si un rançongiciel chiffre ses fichiers, c’est le
travail du cabinet qui disparaît. Et l’avocat qui plaide l’après-midi veut retrouver sur son portable le dossier
qu’il a préparé le matin au bureau.

Il faut donc sauvegarder le coffre et le partager entre plusieurs postes. La difficulté est que ces fichiers sont
**couverts par le secret professionnel**, et contiennent des données personnelles de clients. Les envoyer chez un
prestataire, même nous, c’est risquer de les exposer.

Cet article explique comment nous avons construit la sauvegarde chiffrée d’e-actes.app : les règles de droit qui
s’imposaient, les risques que nous avons identifiés, et ce que nous avons fait pour chacun. Il dit aussi ce que la
sauvegarde ne fait pas.

## Ce que le droit impose

### Le secret professionnel ne se délègue pas

Le secret de l’avocat est général, absolu et illimité dans le temps (article 66-5 de la loi du 31 décembre 1971,
article 2 du Règlement intérieur national). Sa violation est pénalement sanctionnée (article 226-13 du Code pénal).
Il couvre les consultations, les correspondances, les pièces du dossier, les notes d’entretien : exactement ce que
contient un coffre.

Confier ces fichiers à un prestataire de stockage ne libère pas l’avocat de son obligation : c’est à lui de
s’assurer que personne d’autre ne peut les lire, ni le prestataire, ni ses salariés, ni son hébergeur, ni une
autorité étrangère qui le contraindrait à les livrer. Un contrat de confidentialité ne suffit pas à garantir cela.
Seul un chiffrement dont le prestataire **n’a pas la clé** le garantit.

### Le RGPD demande des mesures proportionnées au risque

Le cabinet est responsable du traitement des données de ses clients. Le RGPD lui demande :

- une **sécurité adaptée au risque**, et cite le chiffrement parmi les mesures attendues (article 32) ;
- de choisir des **sous-traitants qui présentent des garanties suffisantes** (article 28) ;
- de **notifier à la CNIL sous 72 heures** toute violation de données, comme la perte d’un ordinateur
  (article 33) ;
- d’en **informer les personnes concernées**, sauf si les données étaient chiffrées et donc inintelligibles
  (article 34, §3, a).

Ce dernier point compte en pratique. Un ordinateur volé dont le disque est chiffré n’oblige pas le cabinet à
écrire à chacun de ses clients ; un ordinateur volé dont le disque est en clair, si.

### Une pièce doit rester intacte

Une pièce produite en justice, un acte signé électroniquement, un courriel versé aux débats : leur valeur tient à
leur intégrité. Une sauvegarde qui « optimise » un PDF, recompresse une photo ou modifie la date d’un fichier peut
altérer une signature ou fragiliser une preuve. La restitution doit être **identique à l’octet près**.

### Effacer, vraiment

Quand un cabinet quitte le service, ses données doivent disparaître, y compris chez le prestataire (droit à
l’effacement, article 17 du RGPD ; obligation de ne pas conserver au-delà du nécessaire). Une copie qui traîne
dans une sauvegarde oubliée est une copie de trop.

## Ce que nous avons écarté

**Les services de stockage grand public** (OneDrive, Dropbox, Google Drive, iCloud) chiffrent les fichiers
pendant le transport et sur leurs disques, mais avec **leurs** clés : le fournisseur peut lire les fichiers, et
peut être contraint de les communiquer. Ils synchronisent aussi les fichiers d’une manière qui se heurte à
Obsidian : fichiers « à la demande » absents du disque, dates réécrites, suppressions propagées.

**La phrase de passe.** La solution habituelle du chiffrement de bout en bout est un mot de passe choisi par
l’utilisateur, dont on dérive la clé. Nous y avons renoncé (voir plus bas) : un mot de passe humain peut être
deviné par essais si la base du service fuit.

## Le principe : le serveur ne sait rien

Tout est chiffré **sur votre poste**, avant de partir. Le service e-actes.app et l’hébergeur du stockage ne
reçoivent que des données illisibles. C’est ce qu’on appelle le **chiffrement de bout en bout**, ou
« zero-knowledge ».

Concrètement, voici ce que nous voyons et ce que nous ne voyons pas :

| Le service ne connaît jamais                | Le service connaît                                    |
| ------------------------------------------- | ----------------------------------------------------- |
| le contenu des fichiers                     | des identifiants tirés au hasard, sans signification  |
| les noms des fichiers et des dossiers       | la taille chiffrée de chaque fichier, leur nombre     |
| l’arborescence du coffre                    | la date des modifications, et quel poste les a faites |
| si deux fichiers sont identiques            | qu’un fichier a été renommé (sans savoir en quoi)     |
| la clé du coffre, la phrase de récupération | les clés **publiques** des postes                     |

La colonne de droite est une **fuite de métadonnées assumée** : on voit qu’il y a de l’activité, pas sur quoi. Même
le nom du coffre est chiffré ; la page de votre compte affiche « Coffre sauvegardé », ou un libellé que vous
choisissez en sachant qu’il est lisible.

Deux détails qui comptent :

- **Pas de déduplication.** Beaucoup de services ne stockent qu’une fois deux fichiers identiques. C’est
  économique, mais cela révèle au serveur que deux fichiers sont égaux, par exemple qu’une même pièce figure dans
  deux dossiers. Nous stockons chaque fichier séparément, sous un identifiant aléatoire.
- **Compression sans perte, avant chiffrement.** Les fichiers qui s’y prêtent sont compressés (Brotli), puis
  chiffrés : le fichier restitué est identique à l’octet près, et le service n’apprend même pas quels fichiers se
  compressaient. Sur un coffre réel de cabinet (41 654 fichiers, 7,5 Go), le gain est de 14 %.

Le stockage est un espace objet compatible S3, privé, dans l’Union européenne, rangé sous des préfixes aléatoires :
lister l’espace ne révèle ni comptes, ni noms.

## Sans mot de passe : des clés d’appareil et douze mots

Le coffre s’ouvre par trois moyens, et aucun n’est un mot de passe.

**La clé de chaque poste.** À l’activation, chaque ordinateur crée sa propre clé, conservée par Obsidian de
manière **non exportable** : aucun programme, pas même e-actes.app, ne peut la lire pour la copier ailleurs. Le
service garde, pour chaque poste, la clé du coffre enfermée dans une enveloppe que seul ce poste sait ouvrir. Rien à
saisir au démarrage ; la clé du coffre n’est jamais écrite sur le disque, seulement gardée en mémoire.

**L’appairage d’un nouveau poste.** Pour ajouter le portable, vous l’annoncez, vous acceptez la demande sur le poste
du bureau, qui affiche un **code de dix caractères**, valable dix minutes. Vous tapez ce code sur le portable. Le
code ne passe jamais par le serveur : il voyage de vos yeux à vos doigts. Il sert à prouver au poste du bureau que
la clé qu’on lui présente est bien celle du portable, et pas une clé glissée par un serveur malveillant.

**La phrase de récupération.** Quand aucun poste n’est disponible (vous n’aviez qu’un ordinateur et on vous l’a
volé), douze mots en français, affichés une seule fois à la création, permettent de rouvrir la sauvegarde. Le
plugin vous demande d’en ressaisir trois, tirés au hasard, pour vérifier que vous les avez notés. La phrase ne part
jamais au serveur. Elle suit la norme BIP-39 (128 bits tirés au hasard, avec une somme de contrôle qui détecte un
mot mal recopié) ; quatre lettres suffisent à reconnaître chaque mot.

**Pourquoi pas de mot de passe ?** Parce qu’une clé dérivée d’un mot de passe humain peut être attaquée par essais :
si la base du service fuite, un attaquant essaie des milliards de mots de passe, hors ligne, sans que personne ne
le voie. Ici, rien de ce que nous stockons ne dérive d’un secret humain : il n’y a rien à deviner. Et il n’y a pas
de mot de passe à oublier, à noter sur un post-it ou à réutiliser ailleurs.

La contrepartie est écrite noir sur blanc à la création : **si tous vos postes et la phrase de récupération sont
perdus, la sauvegarde est irrécupérable**. Personne, pas même nous, ne peut la rouvrir. C’est la conséquence
directe du fait que nous ne pouvons pas la lire.

## Les risques, un par un

Nous avons écrit un modèle de menace, puis fait relire le protocole. Voici les situations envisagées et ce qui y
répond.

### Un serveur curieux, une fuite de la base ou du stockage

Quelqu’un lit tout ce que nous stockons : un administrateur indiscret, un pirate, une réquisition. Il obtient des
fichiers chiffrés, des noms chiffrés, des enveloppes de clés qu’il ne peut pas ouvrir, et aucun mot de passe à
attaquer. Chaque fichier a sa propre clé ; aucune clé ne sert deux fois.

### Un serveur malveillant

Plus subtil : un serveur qui ne se contente pas de lire, mais **ment**. Il pourrait :

- servir une ancienne version d’un fichier comme si c’était la dernière ;
- associer le contenu d’un fichier au nom d’un autre ;
- faire croire qu’un fichier a été supprimé ;
- revenir à un état ancien du coffre, pour faire réapparaître ou disparaître des fichiers ;
- glisser sa propre clé parmi celles des postes autorisés, pour recevoir la clé du coffre.

Chacune de ces manœuvres est **détectée par vos postes**. Tout ce que le serveur manipule en clair (numéro de
version, lien entre un fichier et son contenu, marque de suppression) est recopié dans la partie chiffrée et
vérifié à la réception. Les modifications forment une **chaîne** dont chaque maillon est signé avec la clé du
coffre : le serveur ne peut ni en retirer, ni en réordonner, ni en inventer. Chaque poste mémorise le dernier
maillon qu’il a vérifié : si le serveur présente un état plus ancien, le poste **s’arrête sans rien appliquer** et
vous alerte. La liste des clés autorisées est elle-même signée avec la clé du coffre : une clé ajoutée par le
serveur est refusée.

Ce qu’un serveur malveillant peut encore faire, c’est **cacher ou effacer** : le chiffrement protège la
confidentialité et l’intégrité, pas la disponibilité. C’est pourquoi vos fichiers restent toujours sur vos postes,
et pourquoi le service ne peut rien effacer de vos postes.

### Le vol ou la perte d’un ordinateur

C’est le risque le plus probable, et celui où le chiffrement de la sauvegarde ne suffit pas : le coffre est **en
clair sur le disque** de l’ordinateur volé, comme n’importe quel fichier. Deux protections se complètent.

**Le chiffrement du disque** (BitLocker sous Windows, FileVault sur Mac, LUKS sous Linux) protège ce qui est sur la
machine. Le plugin vérifie s’il est actif. S’il ne l’est pas, l’activation de la sauvegarde s’arrête sur une étape
qu’on ne peut pas passer sans répondre : explication, lien vers la marche à suivre, et case « Je comprends le
risque » à cocher. Ensuite, un bandeau reste affiché et des rappels reviennent tant que le disque n’est pas
chiffré ; la page de votre compte le signale en rouge. C’est aussi ce qui vous dispense, en cas de vol, d’informer
chaque client (article 34 du RGPD).

**La révocation** protège tout le reste. Depuis n’importe quel navigateur, même un téléphone, le bouton
« Appareil perdu ou volé ? » de votre compte retire le poste en un clic. L’effet est immédiat : chaque requête
vérifie que le poste est toujours autorisé, sans attendre l’expiration de sa session. Puis la clé du coffre est
**changée** automatiquement par un de vos autres postes, sans rien saisir : ce qui sera écrit ensuite est
illisible pour le poste volé. Les fichiers anciens sont rechiffrés avec la nouvelle clé en tâche de fond, en trente
jours au plus. Si le poste volé était votre seul ordinateur, le changement de clé est la première chose que fait le
poste neuf, rouvert avec la phrase de récupération.

Vous pouvez aussi demander l’**effacement à distance** du coffre sur le poste volé. Nous le présentons pour ce qu’il
est, une mesure d’appoint : il ne fonctionne que si le voleur démarre l’ordinateur, ouvre Obsidian et le laisse se
connecter.

### Un rançongiciel, une erreur, une suppression massive

Une sauvegarde qui se synchronise propage aussi les catastrophes : si un poste efface ou chiffre tout le coffre, les
autres postes risquent de suivre. Plusieurs barrières s’y opposent.

- **Sur le poste** : au-delà de cinquante fichiers ou de 10 % du coffre supprimés d’un coup, le plugin demande
  confirmation, à l’envoi comme à la réception.
- **Sur le serveur**, ce qu’un logiciel malveillant installé sur le poste ne peut pas contourner : une modification
  qui détruit ou remplace plus de 10 % du coffre, ou plus de deux cents fichiers en une heure, est mise en
  **quarantaine**. Rien n’est effacé ; vous êtes alerté par courriel, et vous **confirmez ou rétablissez** l’état
  d’avant depuis le site.
- **Délai de grâce** : un contenu remplacé ou supprimé reste trente jours dans le stockage avant d’être effacé.
- **Les opérations irréversibles** (remplacer ou supprimer la sauvegarde) exigent une confirmation sur le site,
  pas seulement depuis le poste.

### Un assistant IA trop curieux

L’assistant IA d’e-actes.app se connecte avec le même compte que le plugin. Il n’a **jamais** accès à la
sauvegarde : l’autorisation correspondante n’est accordée qu’au plugin installé sur vos postes. Un assistant ne peut
ni lire ni effacer la sauvegarde.

### Un autre compte

Plusieurs cabinets partagent le même service. Chaque ligne de la base porte l’identifiant de son compte, et la base
elle-même refuse de montrer une ligne d’un autre compte (« Row Level Security »). Les adresses de stockage sont
calculées par le serveur, jamais à partir d’une donnée envoyée par le poste. Chaque route du service est testée avec
le jeton d’un autre compte : elle ne doit rien voir.

### Nos propres identifiants

Si les identifiants de stockage de notre service venaient à fuiter, ils ne permettraient pas d’effacer : le service
qui répond à vos postes n’a **pas le droit d’effacer**. Seule une tâche séparée, avec ses propres identifiants,
efface les contenus arrivés au terme de leur délai.

## Les défis techniques

Au-delà de la sécurité, faire en sorte qu’une sauvegarde chiffrée **marche tous les jours** a demandé de résoudre
des problèmes moins visibles.

**Deux programmes, un même octet.** Le chiffrement est fait par le plugin (écrit en TypeScript) et vérifié en partie
par le service (écrit en Java). Un seul octet de différence dans la manière d’encoder une donnée suffit à rendre une
signature valide d’un côté et invalide de l’autre. Nous avons figé un format restreint, et un **jeu de vecteurs de
test** produit par un troisième programme indépendant : les deux implémentations doivent retrouver exactement les
mêmes résultats, et refuser exactement les mêmes données piégées (format altéré, clé substituée, maillon de chaîne
faux…). Ce contrôle tourne à chaque modification du code.

**Deux postes qui modifient le même fichier.** Le plugin compare champ par champ : si l’un a renommé le fichier et
l’autre a modifié son contenu, les deux changements sont gardés. Si les deux ont modifié le contenu, rien n’est
fusionné ni écrasé : la version de l’autre poste est gardée, la vôtre est enregistrée à côté, sous un nom qui
l’indique.

**Windows, Mac, Linux.** Un Mac écrit les accents autrement qu’un PC ; Windows interdit certains caractères et
certains noms (`CON`, `AUX`…) ; `Note.md` et `note.md` sont le même fichier sous Windows mais pas sous Linux. Le
plugin corrige les noms dès leur enregistrement et vous le signale, pour que le coffre se reproduise à l’identique
sur tous les systèmes.

**Les autres synchronisations.** Si le coffre est aussi synchronisé par Obsidian Sync ou un plugin de
synchronisation, la sauvegarde refuse de s’activer : deux services qui répliquent les mêmes fichiers se renvoient
sans fin leurs modifications. Si le coffre est dans un dossier OneDrive, Dropbox ou iCloud, elle avertit, et ne lit
jamais un fichier « à la demande » dont le contenu n’est pas sur le disque, ni ne le prend pour un fichier supprimé.

**Des postes à des versions différentes.** Obsidian ne met pas les plugins à jour tout seul, et un portable peut
rester des semaines fermé. Chaque poste annonce sa version ; un plugin trop ancien est arrêté **sans rien perdre**
(ses modifications attendent la mise à jour), et un changement de format se fait en deux temps, pour qu’aucun poste
ne reçoive jamais des données qu’il ne sait pas lire.

**Sauvegarder la sauvegarde.** Le registre du service (la chaîne des modifications, les enveloppes de clés) est dans
une base de données. Elle est elle-même sauvegardée chaque jour, chiffrée avec une clé conservée hors de
l’hébergement, avec une rotation de sept sauvegardes quotidiennes, quatre hebdomadaires et douze mensuelles, et une
restauration d’essai automatique chaque mois. Si nous devions restaurer une sauvegarde de la veille, vos postes
verraient l’état reculer, s’arrêteraient, et vous proposeraient de republier leurs dernières modifications : rien
de ce qui est sur vos postes n’est perdu.

**Tenir la charge.** Mesuré sur un coffre de 50 000 fichiers : l’envoi initial prend environ trois minutes sur
une machine de test, sans le réseau, la reconstitution d’un poste neuf un peu plus de deux. Sur un vrai cabinet, c’est
votre connexion qui fixe le rythme : compter environ une heure pour 20 Go à 50 Mbit/s. Les notes arrivent en
premier, pour que le coffre soit consultable très vite.

## Pourquoi le code est ouvert

Tout ce qui précède est une promesse : « nous ne pouvons pas lire vos dossiers ». Un avocat n’a aucune raison de
croire un prestataire sur parole quand le secret professionnel est en jeu. La seule réponse sérieuse est de
permettre de **vérifier**. C’est pourquoi le code d’e-actes.app est public, sous licence libre GPL-3.0.

**Le chiffrement se fait dans un code que chacun peut lire.** Vos fichiers sont chiffrés par le plugin installé
sur votre poste, avant de partir. Ce plugin est
[publié sur GitHub](https://github.com/eflorent2020/e-actes-obsidian-plugin) : un informaticien du cabinet, un
expert mandaté par l’Ordre, un chercheur en sécurité peut constater que les fichiers sont bien chiffrés avant
l’envoi, que la clé ne part jamais, que la phrase de récupération reste sur le poste. Avec un logiciel fermé, il
faudrait nous croire ; ici, on peut regarder.

**La méthode est publique, seule la clé est secrète.** C’est un principe ancien de la cryptographie : un système
sûr ne repose pas sur le secret de son fonctionnement, mais seulement sur celui de ses clés. Le protocole de la
sauvegarde est donc entièrement documenté, avec les algorithmes utilisés, qui sont des standards éprouvés (AES-256,
courbes elliptiques P-256, HMAC, SHA-256) et non des inventions maison. Le publier ne donne aucun avantage à un
attaquant ; le cacher empêcherait seulement les spécialistes d’y trouver une erreur.

**Les vecteurs de test sont publics aussi.** Le jeu de données qui sert à vérifier nos deux implémentations est
dans le dépôt : n’importe qui peut écrire sa propre implémentation et constater qu’elle retrouve les mêmes
résultats, et refuse les mêmes données piégées.

**Vous n’avez pas à faire confiance au serveur.** Le code du service est public lui aussi, mais la sécurité n’en
dépend pas : le protocole est conçu pour qu’un serveur qui mentirait soit détecté par vos postes (voir « Un serveur
malveillant » plus haut). Ce qui compte, c’est le code qui tourne chez vous, et celui-là, vous pouvez le lire.

**Pas d’enfermement.** Vos fichiers restent sur vos postes, en clair, dans le format ouvert d’Obsidian. Le code de
la sauvegarde ne disparaîtrait pas avec son éditeur : la licence GPL-3.0 permet à quiconque de le reprendre, de le
corriger et de le faire vivre.

Le code ouvert **permet** l’audit, il ne le remplace pas : qu’un code soit lisible ne signifie pas que quelqu’un
l’a lu. C’est une invitation. Si vous ou votre informaticien trouvez une faiblesse, signalez-la-nous : elle sera
corrigée, et la correction sera publique, elle aussi.

## Effacer pour de bon

Supprimer votre compte se demande sur le site, puis se **confirme par un lien envoyé par courriel**, valable trente
minutes : un mot de passe volé ne suffit pas à détruire votre sauvegarde, il faudrait aussi votre boîte aux lettres.
Une fois le lien utilisé, l’effacement est **immédiat**, sans délai de grâce : la base et le stockage sont vidés en
quelques minutes, et un courriel le confirme.

Il reste les sauvegardes de notre base déjà faites. Le contenu de votre coffre n’y figure pas (il est dans le
stockage, déjà effacé) ; ce qui y reste est chiffré et ne désigne plus rien. Un compte supprimé n’est jamais
restauré, et ses traces disparaissent de ces sauvegardes au fil de leur rotation, en douze mois au plus.

## Ce que la sauvegarde ne fait pas

Une fonction de sécurité doit dire ses limites.

- **Pas d’historique.** Le service garde le dernier état du coffre, pas ses versions passées. Une modification
  malheureuse se propage aux autres postes ; seuls le délai de grâce et la quarantaine permettent de revenir sur une
  destruction. Pour remonter à une date, gardez une sauvegarde classique de vos postes en plus.
- **Un poste ouvert donne tout.** Quelqu’un qui utilise votre ordinateur pendant que votre session est ouverte lit
  le coffre, comme il lirait vos fichiers. Verrouillez l’écran automatiquement.
- **La révocation n’efface pas le passé.** Elle empêche le poste volé de lire ce qui sera écrit ensuite ; elle ne
  protège pas ce qui était déjà sur son disque. Seul le chiffrement du disque le fait.
- **Nous voyons l’activité.** Le nombre de fichiers, leur taille chiffrée, le rythme des modifications.
- **Tout perdre, c’est tout perdre.** Sans aucun poste ni phrase de récupération, personne ne peut rouvrir la
  sauvegarde.
- **Pas de fichier de plus de 200 Mo.** Les très gros fichiers ne sont pas encore sauvegardés ; ils vous
  sont signalés.

## Les bons réflexes

1. **Chiffrez le disque** de chaque poste avant d’activer la sauvegarde.
2. **Notez les douze mots** sur papier, rangez la feuille avec les documents importants du cabinet, pas dans le
   coffre ni dans un courriel.
3. **Ajoutez vos postes par appairage**, depuis un poste déjà relié.
4. **Gardez l’adresse du site** à portée de main : en cas de vol, la révocation se fait depuis n’importe quel
   navigateur, en quelques secondes.
5. **Sortez le coffre** de OneDrive, Dropbox ou iCloud, et n’activez pas d’autre synchronisation.
6. **Lisez les alertes** : quarantaine, retour en arrière, disque non chiffré. Elles ne s’affichent que quand il y a
   une décision à prendre.

## Le vocabulaire en un coup d’œil

| Terme                       | Ce que c’est                                                                 |
| --------------------------- | ---------------------------------------------------------------------------- |
| Chiffrement de bout en bout | les données sont chiffrées sur votre poste ; le service n’a pas la clé       |
| Clé d’appareil              | la clé propre à chaque poste, qui ne peut pas être copiée                    |
| Appairage                   | l’ajout d’un poste par un code affiché sur un autre poste déjà relié         |
| Phrase de récupération      | douze mots, notés à la création, pour rouvrir la sauvegarde sans aucun poste |
| Révocation                  | le retrait d’un poste perdu ou volé, effectif à la requête suivante          |
| Rotation de clé             | le changement de la clé du coffre après une révocation                       |
| Quarantaine                 | une destruction massive retenue par le service jusqu’à votre confirmation    |
| Délai de grâce              | les trente jours pendant lesquels un contenu supprimé reste récupérable      |
| Chiffrement du disque       | BitLocker, FileVault ou LUKS : protège les fichiers d’un ordinateur éteint   |
| Code ouvert                 | un code public, que chacun peut lire et vérifier (licence GPL-3.0)           |

## Pour commencer

La sauvegarde s’active dans les réglages d’e-actes.app, section « Sauvegarde chiffrée », avec votre compte. La
marche à suivre, y compris pour ajouter un poste ou reconstituer un ordinateur neuf, est sur la page
[Démarrer](/demarrer).
