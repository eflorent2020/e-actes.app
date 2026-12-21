import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../ui/icon';
import { PageHero, SectionHead } from '../ui/page-hero';
import { LINKS } from '../content/site';
import { ROUTES } from '../routes';

export const routeMeta: RouteMeta = {
  title: 'Sécurité et secret professionnel · e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Ce qui sort de votre poste, ce qui n’en sort jamais, et où sont rangés vos secrets : la sécurité du plugin e-actes.app expliquée aux avocats, limites comprises.',
    },
  ],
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
        commerciale, ce qui reste sur votre poste, ce qui en sort, vers qui, et ce que le plugin ne
        protège pas à votre place.
      </span>
    </ea-page-hero>

    <!-- Principes -------------------------------------------------------- -->
    <section class="section section--tight">
      <div class="wrap">
        <div class="grid grid--3">
          @for (p of principles; track p.title) {
            <article class="card card--accent">
              <div class="card__icon"><ea-icon [name]="p.icon" [size]="22" /></div>
              <h3>{{ p.title }}</h3>
              <p>{{ p.text }}</p>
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
          text="Le plugin s’exécute dans Obsidian, sur votre ordinateur. Il n’existe pas de serveur e-actes par lequel transiteraient vos dossiers."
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
                    >{{ e.service }}<small>{{ e.when }}</small></b
                  >
                  <span>{{ e.what }}</span>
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
              L’assistant passe par le plugin Claudian, avec votre clé d’API. Ce qu’il lit part chez
              son fournisseur : c’est pourquoi e-actes.app ne lui ouvre, par défaut, que le bac à
              sable anonymisé et la documentation du cabinet.
            </p>
            <ul class="feature__points">
              <li>
                <ea-icon name="mask" [size]="20" />
                <div>
                  <h4>Anonymisation locale</h4>
                  <p>
                    Moteur stella compilé en WebAssembly, embarqué dans le plugin. Rien à installer,
                    aucun appel réseau, même résultat sous Windows, macOS et Linux.
                  </p>
                </div>
              </li>
              <li>
                <ea-icon name="lock" [size]="20" />
                <div>
                  <h4>Dictionnaire chiffré</h4>
                  <p>
                    La table qui relie chaque jeton à un nom est chiffrée par un mot de passe et
                    rangée avec la copie.
                  </p>
                </div>
              </li>
              <li>
                <ea-icon name="shield" [size]="20" />
                <div>
                  <h4>Permissions écrites</h4>
                  <p>
                    Le plugin écrit les règles qui interdisent à l’assistant les vrais dossiers.
                    Vous pouvez les lire dans le dossier <span class="path">.claude/</span> du
                    coffre.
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

    <!-- Limites ------------------------------------------------------------ -->
    <section class="band section" aria-labelledby="limites-h">
      <div class="wrap wrap--narrow">
        <ea-section-head
          headingId="limites-h"
          eyebrow="Votre part"
          text="Le plugin ne remplace ni la sécurité de votre poste ni votre jugement. Ce qu’il ne fait pas :"
        >
          Ce que nous ne promettons pas
        </ea-section-head>
        <ul class="rule-list">
          @for (l of limits; track l) {
            <li><ea-icon name="info" [size]="18" /><span [innerHTML]="l"></span></li>
          }
        </ul>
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
              Le plugin est publié sous licence GPL-3.0. Le dépôt ne contient que du code : vos
              données vivent dans votre coffre, hors du dossier du plugin.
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

  protected readonly principles = [
    {
      icon: 'file',
      title: 'Vos fichiers, sur votre disque',
      text: 'Chaque dossier est du Markdown ordinaire, lisible sans le plugin et sans Obsidian. Pas de base de données, pas de format propriétaire, pas d’enfermement.',
    },
    {
      icon: 'cloud-off',
      title: 'Aucun serveur e-actes',
      text: 'Vos dossiers ne passent par aucun serveur à nous, aucune synchronisation chez nous. Un compte e-actes.app est nécessaire pour l’OCR et le serveur MCP : il ne sert qu’à en réguler l’accès.',
    },
    {
      icon: 'eye',
      title: 'Aucune télémétrie',
      text: 'Ni mesure d’audience, ni publicité, ni rapport d’erreur automatique. Ce site non plus : aucun cookie de suivi, polices auto-hébergées.',
    },
  ];

  protected readonly local = [
    'Dossiers, procédures, actes, pièces, délais, audiences, en notes Markdown.',
    'L’anonymisation : moteur embarqué, aucun appel réseau.',
    'La conversion des courriels déposés en pièces (.eml, .msg).',
    'Le calcul des délais, les rappels et l’agenda agenda.ics.',
    'Le cache des réponses Légifrance et Judilibre (SQLite local).',
  ];

  protected readonly egress = [
    {
      service: 'Légifrance, Judilibre',
      when: 'vérification, recherche',
      what: 'Pour la vérification des références et les fiches de jurisprudence du plugin : des références d’articles et de décisions. Jamais le texte de l’acte ni le contenu du dossier. Par votre propre compte PISTE.',
    },
    {
      service: 'ocr.e-actes.app',
      when: 'numérisation d’une pièce',
      what: 'Uniquement le document que vous choisissez de numériser (ou les nouvelles pièces, si vous avez activé la reconnaissance automatique). Le service ne conserve rien ; il est hébergé chez Scaleway.',
    },
    {
      service: 'Compte e-actes.app',
      when: 'accès à l’OCR et au MCP',
      what: 'Votre identification, pour autoriser l’accès à ces deux services. L’autorisation est liée à votre appareil et révocable. Aucun contenu de dossier.',
    },
    {
      service: 'mcp.e-actes.app',
      when: 'recherche juridique de l’assistant',
      what: 'Les recherches de l’assistant dans le droit français : un article, une décision, une question de droit. Jamais le contenu du dossier. Le service ne stocke pas ces recherches : il ne garde que le volume d’utilisation (code ouvert, vérifiable).',
    },
    {
      service: 'Votre messagerie',
      when: 'courrier',
      what: 'Votre serveur IMAP/SMTP ou Outlook. Vous relisez et cliquez sur Envoyer : le plugin n’envoie jamais rien seul.',
    },
    {
      service: 'Service-Public.fr',
      when: 'annuaire des juridictions',
      what: 'Un nom de juridiction ou un numéro de département.',
    },
    {
      service: 'Fournisseur de l’assistant',
      when: 'quand vous lancez l’assistant',
      what: 'Ce que l’assistant lit : par défaut, le bac à sable anonymisé et la documentation du cabinet.',
    },
  ];

  protected readonly limits = [
    'Les mots de passe et clés d’API sont rangés dans le fichier de réglages du plugin (<code>data.json</code>), en clair dans le dossier du coffre. Protégez le poste : chiffrement du disque, session verrouillée.',
    'Les journaux du plugin (<code>data.json</code>, <code>journal.log</code>) peuvent contenir des noms de clients et des chemins. Ne les partagez pas, ne les versionnez pas.',
    'La synchronisation du coffre (Obsidian Sync, un dossier partagé, un disque réseau) relève de votre choix et de votre prestataire.',
    'Le plugin ne décide pas à votre place ce qui peut être confié à une IA. Les dates calculées restent « à vérifier », les références contrôlées restent à relire.',
  ];
}
