import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { pageMeta } from '../content/page-meta';
import { ROUTES } from '../routes';
import { EaIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';

const TITLE = 'Accessibilité · alex-app.fr';
const DESCRIPTION =
  'Accessibilité d’alex-app.fr : objectif WCAG 2.2 AA, ce qui est vérifié à chaque version, les limites connues et comment signaler un problème.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.accessibilite),
};

/**
 * La déclaration d'accessibilité, mise en forme selon le « legal design » : l'essentiel d'abord (quatre cartes), ce
 * qui est vérifié et ce qui ne l'est pas en listes visuelles, le recours en étapes, puis le cadre précis (référentiel,
 * statut, méthode, date), sans rien retirer de la déclaration.
 */
@Component({
  selector: 'ea-accessibilite',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [PageHero, EaIcon, RouterLink],
  template: `
    <ea-page-hero eyebrow="Informations légales">
      <span heading>Accessibilité</span>
      <span lede
        >alex-app.fr doit pouvoir s’utiliser au clavier, avec un lecteur d’écran, un agrandissement
        de l’affichage ou une commande vocale. Voici où nous en sommes.</span
      >
    </ea-page-hero>

    <div class="wrap legal">
      <section class="legal__wide" aria-labelledby="a11y-essentiel">
        <h2 id="a11y-essentiel">L’essentiel</h2>
        <div class="grid grid--4">
          @for (c of essentials; track c.title) {
            <article class="card" [class.card--accent]="c.accent">
              <div class="card__icon"><ea-icon [name]="c.icon" [size]="22" /></div>
              <h3>{{ c.title }}</h3>
              <p>{{ c.text }}</p>
              @if (c.mail) {
                <p>
                  <a [href]="'mailto:' + support">{{ support }}</a>
                </p>
              }
            </article>
          }
        </div>
      </section>

      <section aria-labelledby="a11y-verifie">
        <h2 id="a11y-verifie">Ce qui est vérifié</h2>
        <p>
          Le {{ date }}, puis automatiquement après chaque nouvelle version du site, avec l’outil
          axe-core (règles WCAG 2.0, 2.1 et 2.2, niveaux A et AA) et des contrôles manuels :
        </p>
        <ul class="card__list" role="list">
          @for (v of verified; track v.title) {
            <li>
              <ea-icon name="check" [size]="16" />
              <span
                ><strong>{{ v.title }}</strong> : {{ v.text }}</span
              >
            </li>
          }
        </ul>
        <p class="field__hint">
          Un outil automatique ne détecte qu’une partie des difficultés possibles : ces
          vérifications ne remplacent pas un audit complet.
        </p>
      </section>

      <section aria-labelledby="a11y-limites">
        <h2 id="a11y-limites">Les limites connues</h2>
        <ul class="card__list a11y-limits" role="list">
          <li>
            <ea-icon name="alert" [size]="16" />
            <span
              ><strong>Paiement</strong> : la page de paiement et le portail client sont fournis par
              Stripe ; leur accessibilité relève de Stripe.</span
            >
          </li>
          <li>
            <ea-icon name="alert" [size]="16" />
            <span
              ><strong>Factures PDF</strong> : le PDF des factures (Factur-X) n’est pas balisé pour
              les lecteurs d’écran ; leurs informations sont aussi dans votre compte.</span
            >
          </li>
          <li>
            <ea-icon name="alert" [size]="16" />
            <span
              ><strong>Application de bureau</strong> : alex-app.fr fonctionne dans Obsidian, dont
              l’accessibilité relève de son éditeur. Pour le clavier et les lecteurs d’écran, la
              <a [routerLink]="ROUTES.installation">page d’installation</a> propose un
              <strong>coffre de départ accessible</strong>, avec le plugin communautaire
              <a href="https://community.obsidian.md/plugins/accessibility-enhancer" rel="noopener"
                >Accessibility Enhancer</a
              >
              (licence MIT, en version bêta selon son auteur, non audité par alex-app.fr).</span
            >
          </li>
        </ul>
      </section>

      <section aria-labelledby="a11y-recours">
        <h2 id="a11y-recours">Un obstacle ? Trois étapes</h2>
        <ol class="steps">
          <li>
            <div>
              <h3>Écrivez-nous</h3>
              <p>
                À <a [href]="'mailto:' + support">{{ support }}</a> : dites-nous la page et ce qui
                vous bloque.
              </p>
            </div>
          </li>
          <li>
            <div>
              <h3>Nous vous répondons</h3>
              <p>
                Nous vous proposons une autre manière d’obtenir l’information ou de réaliser
                l’opération, et nous corrigeons le défaut.
              </p>
            </div>
          </li>
          <li>
            <div>
              <h3>Sans réponse satisfaisante : le Défenseur des droits</h3>
              <p>
                Saisissez le
                <a href="https://www.defenseurdesdroits.fr" rel="noopener">Défenseur des droits</a>
                par son formulaire en ligne, auprès du délégué de votre région, ou par courrier
                gratuit, sans affranchissement : Défenseur des droits, Libre réponse 71120, 75342
                Paris CEDEX 07.
              </p>
            </div>
          </li>
        </ol>
      </section>

      <section aria-labelledby="a11y-cadre">
        <h2 id="a11y-cadre">Le cadre, précisément</h2>
        <dl class="kv">
          <dt>Référentiel visé</dt>
          <dd>
            WCAG 2.2, niveau AA (Règles pour l’accessibilité des contenus web), référence du RGAA
            4.1.
          </dd>
          <dt>Statut</dt>
          <dd>
            Démarche volontaire : alex-app.fr n’est pas soumis à l’obligation prévue par l’article
            47 de la loi n° 2005-102 du 11 février 2005.
          </dd>
          <dt>État</dt>
          <dd>
            Aucun audit selon le RGAA n’a encore été réalisé : aucun taux de conformité au RGAA
            n’est revendiqué.
          </dd>
          <dt>Technologies</dt>
          <dd>HTML, CSS, WAI-ARIA lorsque nécessaire, JavaScript (Angular).</dd>
          <dt>Méthode</dt>
          <dd>
            axe-core sous Chromium, à 1280 et 390 pixels de large ; contrôles manuels au clavier.
          </dd>
          <dt>Déclaration</dt>
          <dd>Établie le {{ date }}.</dd>
        </dl>
      </section>
    </div>
  `,
})
export default class AccessibilitePage {
  protected readonly ROUTES = ROUTES;
  protected readonly support = 'support@alex-app.fr';
  protected readonly date = '29 décembre 2026';

  protected readonly essentials = [
    {
      icon: 'target',
      title: 'Objectif : WCAG 2.2 AA',
      text: 'La référence internationale, reprise par le RGAA. Une démarche volontaire.',
      accent: true,
    },
    {
      icon: 'scan',
      title: 'Vérifié à chaque version',
      text: 'Toutes les pages, sur ordinateur et téléphone : aucune non-conformité détectée.',
    },
    {
      icon: 'info',
      title: 'Pas encore d’audit RGAA',
      text: 'Aucun taux de conformité au RGAA n’est donc annoncé.',
    },
    {
      icon: 'mail',
      title: 'Un obstacle ? Écrivez-nous',
      text: 'Nous vous proposons une autre façon d’obtenir l’information.',
      mail: true,
    },
  ];

  protected readonly verified = [
    {
      title: 'Toutes les pages publiques et l’espace client',
      text: 'pages connectées, connexion, inscription, mots de passe ; aucune non-conformité détectée',
    },
    {
      title: 'Le clavier',
      text: 'lien d’accès direct au contenu, ordre de tabulation, focus visible, onglets du compte aux flèches, menu mobile',
    },
    {
      title: 'Les formulaires',
      text: 'chaque champ a son libellé, les erreurs sont reliées à leur champ, le focus va au premier champ à corriger',
    },
    {
      title: 'Les contrastes',
      text: 'un rapport d’au moins 4,5:1 pour le texte',
    },
    {
      title: 'Les animations',
      text: 'les démonstrations qui changent seules ont un bouton Pause / Lecture et s’arrêtent si l’appareil demande de réduire les animations',
    },
  ];
}
