---
title: 'Accessibilité'
slug: accessibilite
---

alex-app.fr veut être utilisable par toutes et tous, notamment au clavier, avec un lecteur d’écran, un agrandissement de l’affichage ou une commande vocale. Le site vise le niveau **AA** des Règles pour l’accessibilité des contenus web (**WCAG 2.2**), référence du Référentiel général d’amélioration de l’accessibilité (RGAA 4.1).

## État de la démarche

Aucun audit selon le RGAA n’a encore été réalisé : le site ne revendique donc aucun taux de conformité au RGAA. alex-app.fr n’est pas soumis à l’obligation d’accessibilité prévue par l’article 47 de la loi n° 2005-102 du 11 février 2005 ; la démarche est volontaire.

## Ce qui est vérifié

Le 29 décembre 2026, puis automatiquement après chaque nouvelle version du site :

- **toutes les pages publiques** et **l’espace client** (pages connectées, connexion, inscription, mots de passe), sur ordinateur et sur téléphone, analysés avec l’outil axe-core selon les règles WCAG 2.0, 2.1 et 2.2 de niveaux A et AA : **aucune non-conformité détectée** ;
- la navigation au **clavier** : lien d’accès direct au contenu, ordre de tabulation, focus visible, onglets du compte au clavier (flèches), menu mobile ;
- les **formulaires** : chaque champ a son libellé, les erreurs sont reliées à leur champ et le focus va au premier champ à corriger ;
- les **contrastes** de couleurs (rapport d’au moins 4,5:1 pour le texte) ;
- les **animations** : les démonstrations qui changent seules ont un bouton Pause / Lecture et s’arrêtent si le réglage « réduire les animations » de l’appareil est activé.

Un outil automatique ne détecte qu’une partie des difficultés possibles : ces vérifications ne remplacent pas un audit complet.

## Limites connues

- **Paiement** : la page de paiement et le portail client sont fournis par Stripe ; leur accessibilité relève de Stripe.
- **Factures PDF** : les factures sont des documents Factur-X dont le PDF n’est pas balisé pour les lecteurs d’écran ; leurs informations sont aussi disponibles dans votre compte.
- **Application de bureau** : le plugin alex-app.fr fonctionne dans Obsidian, dont l’accessibilité relève de son éditeur. Pour le clavier et les lecteurs d’écran, la [page d’installation](/installation) propose un **coffre de départ accessible** : il ajoute le plugin communautaire [Accessibility Enhancer](https://community.obsidian.md/plugins/accessibility-enhancer) (licence MIT, en version bêta selon son auteur), qui complète l’interface d’Obsidian (navigation au clavier, rôles et noms des éléments, focus visible, annonces, animations réduites). Il n’a pas été audité par alex-app.fr.

## Technologies et environnement de test

HTML, CSS (WAI-ARIA lorsque nécessaire), JavaScript (Angular). Vérifications avec axe-core sous Chromium, à 1280 et 390 pixels de large, et contrôles manuels au clavier.

## Signaler un problème

Si vous ne parvenez pas à accéder à un contenu ou à un service, écrivez à [support@alex-app.fr](mailto:support@alex-app.fr) : nous vous répondons et vous proposons une autre manière d’obtenir l’information ou de réaliser l’opération.

## Voies de recours

Si vous avez signalé un défaut d’accessibilité sans obtenir de réponse satisfaisante, vous pouvez saisir le [Défenseur des droits](https://www.defenseurdesdroits.fr) : formulaire en ligne, délégué de votre région, ou courrier gratuit, sans affranchissement, à Défenseur des droits, Libre réponse 71120, 75342 Paris CEDEX 07.

_Déclaration établie le 29 décembre 2026._
