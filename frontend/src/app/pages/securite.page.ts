import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../ui/icon';
import { PageHero, SectionHead } from '../ui/page-hero';
import { linkifyBrand } from '../ui/link';
import { LINKS } from '../content/site';
import { pageMeta } from '../content/page-meta';
import { ROUTES } from '../routes';

const TITLE = 'Sécurité et secret professionnel de l’avocat · alex-app.fr';
const DESCRIPTION =
  'Secret professionnel et RGPD : ce qui reste sur votre poste, ce qui en sort chiffré, l’hébergement en France. La sécurité d’alex-app.fr pour les avocats.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.securite),
};

@Component({
  selector: 'ea-securite',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon, PageHero, SectionHead],
  template: `
    <ea-page-hero eyebrow="Sécurité et confidentialité">
      <span heading>Le secret professionnel, <em>par construction</em></span>
      <span lede>
        Un outil de cabinet se juge sur ce qu’il fait de vos dossiers. Voici, sans formule
        commerciale, ce qui reste sur votre poste, ce qui en sort, vers qui.
      </span>
    </ea-page-hero>

    <!-- Principes -------------------------------------------------------- -->
    <section class="section section--tight">
      <div class="wrap">
        <div class="grid grid--3">
          @for (p of principles; track p.title) {
            <article class="card card--accent">
              <div class="card__icon"><ea-icon [name]="p.icon" [size]="22" /></div>
              <h2>{{ p.title }}</h2>
              <p [innerHTML]="linkifyBrand(p.text)"></p>
            </article>
          }
        </div>
      </div>
    </section>

    <!-- Frontière réseau ---------------------------------------------------- -->
    <section id="sorties" class="band section" aria-labelledby="sorties-h">
      <div class="wrap">
        <ea-section-head
          headingId="sorties-h"
          eyebrow="Frontière réseau"
          text="L’application s’exécute dans Obsidian, sur votre ordinateur. Il n’existe pas de serveur Alex par lequel transiteraient vos dossiers."
          [linkify]="true"
        >
          Ce qui reste, <em>ce qui sort</em>
        </ea-section-head>

        <div class="boundary">
          <div class="boundary__local">
            <h3><ea-icon name="laptop" [size]="22" /> Reste sur votre poste</h3>
            <ul class="ticks">
              @for (item of local; track item) {
                <li>
                  <ea-icon name="check" [size]="18" /><span>{{ item }}</span>
                </li>
              }
            </ul>
          </div>

          <div class="boundary__out">
            <h3><ea-icon name="external" [size]="20" /> Sort, seulement quand vous l’utilisez</h3>
            <ul class="egress">
              @for (e of egress; track e.service) {
                <li>
                  <b
                    ><span [innerHTML]="linkifyBrand(e.service)"></span
                    ><small [innerHTML]="linkifyBrand(e.when)"></small
                  ></b>
                  <span [innerHTML]="linkifyBrand(e.what)"></span>
                </li>
              }
            </ul>
          </div>
        </div>
      </div>
    </section>

    <!-- L'assistant IA -------------------------------------------------- -->
    <section class="section" aria-labelledby="ia-h">
      <div class="wrap">
        <div class="feature">
          <div>
            <p class="eyebrow">Et l’assistant IA ?</p>
            <h2 class="feature__title" id="ia-h">
              Il ne lit que ce que vous avez <em>anonymisé</em>.
            </h2>
            <p class="lede">
              L’assistant s’appuie sur un modèle d’IA : celui de Mistral AI, exécuté en Europe, avec
              l’offre avec IA d’alex-app.fr, ou celui de votre propre fournisseur. Ce qu’il lit est
              transmis au fournisseur du modèle : c’est pourquoi alex-app.fr ne lui ouvre, par
              défaut, que le bac à sable anonymisé et la documentation du cabinet.
            </p>
            <ul class="feature__points">
              <li>
                <ea-icon name="mask" [size]="20" />
                <div>
                  <h3>Anonymisation locale</h3>
                  <p>
                    Moteur
                    <a href="https://stll.app/fr/product/anonymization/" rel="noopener">stella</a>
                    compilé en WebAssembly, embarqué dans l’application. Rien à installer, aucun
                    appel réseau, même résultat sous Windows, macOS et Linux.
                  </p>
                </div>
              </li>
              <li>
                <ea-icon name="lock" [size]="20" />
                <div>
                  <h3>Dictionnaire chiffré</h3>
                  <p>
                    La table qui relie chaque jeton à un nom est chiffrée par un mot de passe et
                    rangée avec la copie.
                  </p>
                </div>
              </li>
              <li>
                <ea-icon name="shield" [size]="20" />
                <div>
                  <h3>Permissions écrites</h3>
                  <p>
                    L’application écrit les règles qui interdisent à l’assistant les vrais dossiers.
                    Elles sont écrites en clair dans le coffre, et vous pouvez les lire (dossiers
                    <span class="path">.opencode/</span> et <span class="path">.claude/</span>).
                  </p>
                </div>
              </li>
            </ul>
            <p style="margin-top: 1.5rem">
              <a class="textlink" [routerLink]="ROUTES.assistant">
                Le workflow complet <ea-icon name="arrow-right" [size]="16" />
              </a>
            </p>
          </div>

          <div class="feature__aside">
            <div class="callout callout--warn">
              <ea-icon name="alert" [size]="18" />
              <div>
                <strong>Seuls les noms de personnes sont remplacés.</strong> Dates, adresses,
                juridictions, montants et numéro de dossier restent lisibles, parce que l’analyse
                juridique en a besoin. Une adresse ou un fait singulier peut suffire à identifier
                votre client, et les initiales d’un jeton restent un indice : relisez la copie avant
                de lancer l’assistant.
              </div>
            </div>
            <div class="callout">
              <ea-icon name="info" [size]="18" />
              <div>
                <strong>La ré-identification est sous contrôle.</strong> « Désanonymiser » ne
                réécrit l’original que s’il n’a pas changé depuis la copie, et seulement après que
                vous avez confirmé la liste des notes concernées.
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- Code ouvert ----------------------------------------------------------- -->
    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Auditable</p>
            <h2>Ne nous croyez pas sur parole : <em>lisez le code.</em></h2>
            <p class="lede" style="margin-top: 0.75rem">
              L’ensemble du code est publié (sources ouvertes), sous licence
              <a href="https://www.gnu.org/licenses/agpl-3.0.html" rel="noopener">AGPL-3.0</a>.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [href]="links.code" rel="noopener">
              Le dépôt GitHub <ea-icon name="external" [size]="15" />
            </a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class SecuritePage {
  protected readonly ROUTES = ROUTES;
  protected readonly links = LINKS;
  protected readonly linkifyBrand = linkifyBrand;

  protected readonly principles = [
    {
      icon: 'file',
      title: 'Vos fichiers, sur votre disque',
      text: 'Chaque dossier est du texte ordinaire, lisible sans l’application et sans Obsidian. Pas de base de données, pas de format propriétaire, pas d’enfermement.',
    },
    {
      icon: 'cloud-off',
      title: 'Aucun serveur Alex',
      text: 'Vos dossiers ne passent par aucun serveur à nous, aucune synchronisation chez nous. Un compte alex-app.fr est nécessaire pour la reconnaissance d’écriture sur les PDF et images et l’accès aux bases Légifrance et Judilibre : il ne sert qu’à en réguler l’accès.',
    },
    {
      icon: 'eye',
      title: 'Aucune télémétrie dans l’application',
      text: 'Ni mesure d’audience, ni publicité, ni rapport d’erreur automatique côté application. Ce site mesure son audience sans cookie ni données personnelles (Simple Analytics) ; aucune publicité, polices auto-hébergées.',
    },
  ];

  protected readonly local = [
    'Dossiers, procédures, actes, pièces, délais, audiences, en notes Markdown.',
    'L’anonymisation : moteur embarqué, aucun appel réseau.',
    'Les courriels déposés dans un dossier, dont les pièces jointes peuvent être rangées comme pièces du dossier.',
    'Le calcul des délais, les rappels et l’export automatique dans votre calendrier habituel.',
  ];

  protected readonly egress = [
    {
      service: 'ocr.alex-app.fr',
      when: 'numérisation d’une pièce',
      what: 'Uniquement le document que vous choisissez de numériser (ou les nouvelles pièces, si vous avez activé la reconnaissance automatique). Le service ne conserve rien ; il est hébergé chez Scaleway.',
    },
    {
      service: 'Compte alex-app.fr',
      when: 'accès à la reconnaissance d’écriture et aux bases Légifrance et Judilibre',
      what: 'Votre identification, pour autoriser l’accès à ces deux services. L’autorisation est liée à votre appareil et révocable. Aucun contenu de dossier.',
    },
    {
      service: 'mcp.alex-app.fr',
      when: 'recherche juridique de l’assistant',
      what: 'Les recherches de l’assistant dans le droit français : un article, une décision, une question de droit. Jamais le contenu du dossier. Le service ne stocke pas ces recherches : il ne garde que le volume d’utilisation (code ouvert, vérifiable).',
    },
    {
      service: 'Votre messagerie',
      when: 'courrier',
      what: 'Votre serveur IMAP/SMTP ou Outlook. Vous relisez et cliquez sur Envoyer : l’application n’envoie jamais rien seule.',
    },
    {
      service: 'Service-Public.fr',
      when: 'annuaire des juridictions',
      what: 'Un nom de juridiction ou un numéro de département.',
    },
    {
      service: 'Annuaire des entreprises (api.gouv.fr)',
      when: 'configuration du cabinet',
      what: 'Le SIREN ou le SIRET que vous saisissez, pour reprendre la raison sociale et l’adresse du cabinet. Données publiques.',
    },
    {
      service: 'Fournisseur de l’assistant',
      when: 'quand vous lancez l’assistant',
      what: 'Ce que l’assistant lit : par défaut, le bac à sable anonymisé et la documentation du cabinet.',
    },
  ];
}
