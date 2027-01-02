import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { AnonDemo } from '../ui/anon-demo';
import { EaIcon } from '../ui/icon';
import { SectionHead } from '../ui/page-hero';
import { VaultMock } from '../ui/vault-mock';
import { linkifyBrand } from '../ui/link';
import { LINKS, SITE } from '../content/site';
import { pageMeta } from '../content/page-meta';
import { ROUTES, SITE_URL } from '../routes';
import { CATALOG_SNAPSHOT, offersJsonLd } from '../content/tarifs';

const TITLE = 'Logiciel pour cabinets d’avocats avec IA juridique · alex-app.fr';
const DESCRIPTION =
  'Logiciel de gestion du cabinet d’avocats : dossiers sur votre poste, IA juridique sur copies anonymisées, modèles Mistral en Europe, hébergement en France.';

/** Questions visibles de la page : le JSON-LD FAQPage doit refléter exactement ce contenu. */
const FAQ = [
  {
    q: 'L’assistant IA voit-il les noms de mes clients ?',
    a: 'Pas par défaut. Il ne lit que le bac à sable, où chaque nom de personne est remplacé par un jeton stable (Jean DUPONT devient JDU_1 dans tout le dossier). Les dates, adresses, juridictions et montants restent lisibles : relisez la copie avant de la confier à l’assistant si ces éléments suffisent à identifier votre client.',
  },
  {
    q: 'Où sont stockés mes dossiers ?',
    a: 'Dans votre coffre Obsidian, sur votre disque, en fichiers Markdown. Il n’y a ni base de données, ni format propriétaire, ni serveur Alex. Vous pouvez lire vos dossiers sans l’application et sans Obsidian.',
  },
  {
    q: 'Quel assistant IA est utilisé ?',
    a: 'Deux possibilités. L’offre avec IA d’alex-app.fr donne accès aux modèles de Mistral AI, exécutés en Europe, sans compte à ouvrir chez un fournisseur : 20 € de crédits par mois sont inclus et le modèle utilisé est indiqué pour chaque requête. Vous pouvez aussi utiliser le fournisseur de votre choix, avec votre propre compte ; vérifiez alors où il héberge ses modèles et ce qu’il conserve de vos échanges. Dans les deux cas, alex-app.fr prépare le contexte (règles du cabinet, organisation des dossiers, compétences) et limite ce que l’assistant peut lire et écrire.',
  },
  {
    q: 'Faut-il créer un compte Alex ?',
    a: 'Oui, pour la reconnaissance d’écriture sur les PDF et images, l’accès aux bases Légifrance et Judilibre pour l’assistant, et la sauvegarde chiffrée. Le compte sert seulement à réguler l’accès à ces services : la sauvegarde est chiffrée sur votre poste, Alex ne peut pas la lire. La gestion du cabinet, l’anonymisation et le courrier fonctionnent sur votre poste.',
  },
  {
    q: 'Sur quels systèmes fonctionne l’application ?',
    a: 'Obsidian pour ordinateur, sous Windows, macOS et Linux. La synchronisation avec Outlook est réservée à Windows ; l’export automatique dans votre calendrier habituel (Google, Apple, Outlook…) fonctionne partout.',
  },
];

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.accueil),
  jsonLd: [
    {
      '@context': 'https://schema.org',
      '@type': 'SoftwareApplication',
      name: 'alex-app.fr',
      applicationCategory: 'BusinessApplication',
      operatingSystem: 'Windows, macOS, Linux (Obsidian desktop)',
      url: SITE_URL,
      description: SITE.description,
      license: 'https://www.gnu.org/licenses/agpl-3.0.html',
      inLanguage: 'fr',
      downloadUrl: LINKS.release,
      screenshot: `${SITE_URL}/brand/og-image.jpg`,
      offers: offersJsonLd(CATALOG_SNAPSHOT),
    },
    {
      '@context': 'https://schema.org',
      '@type': 'Organization',
      name: 'alex-app.fr',
      url: SITE_URL,
      logo: `${SITE_URL}/brand/icon-512.png`,
      email: LINKS.mail.contact,
      sameAs: [LINKS.code],
    },
    {
      '@context': 'https://schema.org',
      '@type': 'WebSite',
      name: 'alex-app.fr',
      url: SITE_URL,
      inLanguage: 'fr',
    },
    {
      '@context': 'https://schema.org',
      '@type': 'FAQPage',
      mainEntity: FAQ.map((item) => ({
        '@type': 'Question',
        name: item.q,
        acceptedAnswer: { '@type': 'Answer', text: item.a },
      })),
    },
  ],
};

@Component({
  selector: 'ea-home',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon, AnonDemo, VaultMock, SectionHead],
  template: `
    <!-- Promesse ------------------------------------------------------------- -->
    <section class="hero">
      <div class="wrap">
        <div>
          <span class="chip chip--brand hero__kicker">
            <ea-icon name="scales" [size]="15" />
            Application complète pour cabinets d’avocats
          </span>
          <h1>L’IA au cabinet, <em>sans lever le secret.</em></h1>
          <p class="lede">
            Le logiciel des cabinets d’avocats où vos dossiers restent des fichiers sur votre
            disque. L’IA juridique ne lit qu’une copie où chaque nom de personne est remplacé par un
            jeton. Mais ce n’est pas tout, Alex en fait beaucoup plus ...
          </p>

          <div class="cluster" style="margin-top: 1.75rem">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.installation">
              Installer l’application
              <ea-icon name="arrow-right" [size]="18" />
            </a>
            <a class="btn btn--secondary btn--lg" [routerLink]="ROUTES.assistant"
              >Voir le workflow IA</a
            >
          </div>

          <ul class="ticks" style="margin-top: 2rem">
            <li>
              <ea-icon name="fire" [size]="18" class="ticks__hot" />
              <span
                ><strong class="ticks__hot">Vos fichiers, sur votre disque</strong> : du Markdown,
                lisible dans vingt ans.</span
              >
            </li>
            <li>
              <ea-icon name="check" [size]="18" />
              <span
                ><strong>Aucun serveur Alex pour vos dossiers, aucune télémétrie.</strong> Le compte
                ne sert qu’à la reconnaissance d’écriture sur les PDF et images et à l’accès aux
                bases Légifrance et Judilibre.</span
              >
            </li>
            <li>
              <ea-icon name="check" [size]="18" />
              <span
                ><strong>Anonymisation locale</strong>, avant que l’assistant ne lise quoi que ce
                soit.</span
              >
            </li>
          </ul>
        </div>

        <ea-anon-demo />
      </div>
    </section>

    <!-- Quatre piliers ------------------------------------------------------- -->
    <section class="section" aria-labelledby="piliers">
      <div class="wrap">
        <ea-section-head
          headingId="piliers"
          eyebrow="Conçu pour la déontologie"
          text="Un assistant IA lit tout ce qu’on lui donne. alex-app.fr choisit ce qu’il reçoit, ce qu’il a le droit de toucher et les règles qu’il suit."
          [linkify]="true"
        >
          Quatre garanties, <em>par construction</em>
        </ea-section-head>

        <div class="grid grid--4">
          @for (p of pillars; track p.title; let i = $index) {
            <article class="pillar">
              <span class="pillar__num">0{{ i + 1 }} · {{ p.tag }}</span>
              <h3>{{ p.title }}</h3>
              <p [innerHTML]="linkifyBrand(p.text)"></p>
              <a class="textlink" [routerLink]="p.route" [fragment]="p.fragment">
                {{ p.more }} <ea-icon name="arrow-right" [size]="15" />
              </a>
            </article>
          }
        </div>
      </div>
    </section>

    <!-- Workflow ----------------------------------------------------------- -->
    <section class="band band--ink section" aria-labelledby="workflow">
      <div class="wrap">
        <ea-section-head
          headingId="workflow"
          eyebrow="Le workflow assistant IA"
          text="Sept temps, dont quatre ne quittent jamais votre poste et un seul confié à l’IA. La décision finale reste à l’avocat."
        >
          Du dossier réel au dossier relu, <em>sans fuite de nom</em>
        </ea-section-head>

        <ol class="flow">
          @for (s of flow; track s.title) {
            <li [class.is-ai]="s.kind === 'ai'" [class.is-human]="s.kind === 'human'">
              <span class="who">{{ s.who }}</span>
              <h3>{{ s.title }}</h3>
              <p>{{ s.text }}</p>
            </li>
          }
        </ol>

        <p class="perimeter">
          <ea-icon name="shield" [size]="16" />
          L’assistant ne peut lire et écrire que dans
          <span class="path">Bac à sable/</span> et <span class="path">Documentation/</span>. Les
          règles de permission sont écrites par l’application.
        </p>
        <p style="margin-top: 1.75rem">
          <a class="btn btn--onDark" [routerLink]="ROUTES.assistant">
            Le détail du workflow <ea-icon name="arrow-right" [size]="16" />
          </a>
        </p>
      </div>
    </section>

    <!-- Règles du cabinet ---------------------------------------------------- -->
    <section class="section section--tight">
      <div class="wrap">
        <figure class="maxim">
          <blockquote>
            « Ne jamais modifier un acte déposé. Ne jamais inventer une jurisprudence. Respecter le
            secret professionnel. »
          </blockquote>
          <figcaption>
            <cite>Les règles du cabinet, écrites pour l’assistant</cite>
          </figcaption>
        </figure>
      </div>
    </section>

    <!-- Le cabinet ----------------------------------------------------------- -->
    <section class="band section" aria-labelledby="cabinet">
      <div class="wrap">
        <div class="feature">
          <div>
            <p class="eyebrow">Gestion du cabinet</p>
            <h2 class="feature__title" id="cabinet">
              Tout le dossier est <em>un ensemble de notes</em>.
            </h2>
            <p class="lede">
              Dossiers, procédures, actes, pièces, délais, audiences, courriels et personnes sont
              des notes Markdown aux propriétés typées. Rien n’est caché dans une base de données :
              un humain, un assistant IA et Obsidian lisent les mêmes fichiers.
            </p>
            <ul class="feature__points">
              @for (f of cabinet; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h3>{{ f.title }}</h3>
                    <p>{{ f.text }}</p>
                  </div>
                </li>
              }
            </ul>
            <p style="margin-top: 1.75rem">
              <a class="textlink" [routerLink]="ROUTES.fonctionnalites">
                Toutes les fonctionnalités <ea-icon name="arrow-right" [size]="16" />
              </a>
              <a
                class="textlink"
                [routerLink]="ROUTES.facturation"
                style="margin-inline-start: 1.5rem"
              >
                Temps et facturation <ea-icon name="arrow-right" [size]="16" />
              </a>
            </p>
          </div>
          <div class="feature__aside">
            <ea-vault-mock />
          </div>
        </div>
      </div>
    </section>

    <!-- Ce qui sort du poste ------------------------------------------------ -->
    <section class="section" aria-labelledby="sorties">
      <div class="wrap">
        <ea-section-head
          headingId="sorties"
          eyebrow="Transparence"
          text="L’application n’a pas de serveur central : vos dossiers restent sur votre poste. Les données n’en sortent que pour quatre usages, chacun vers le service qui le traite. Un compte alex-app.fr régule seulement la reconnaissance d’écriture sur les PDF et images et l’accès aux bases Légifrance et Judilibre."
          [linkify]="true"
        >
          Ce qui sort de votre poste, <em>et rien d’autre</em>
        </ea-section-head>

        <div class="grid grid--4">
          @for (e of egress; track e.title) {
            <article class="card">
              <div class="card__icon"><ea-icon [name]="e.icon" [size]="22" /></div>
              <h3>{{ e.title }}</h3>
              <p [innerHTML]="linkifyBrand(e.text)"></p>
            </article>
          }
        </div>
        <p style="margin-top: 2rem">
          <a class="textlink" [routerLink]="ROUTES.securite" fragment="sorties">
            Le détail, service par service <ea-icon name="arrow-right" [size]="16" />
          </a>
        </p>
      </div>
    </section>

    <!-- Questions ---------------------------------------------------------- -->
    <section class="band section" aria-labelledby="faq">
      <div class="wrap wrap--narrow">
        <ea-section-head headingId="faq" eyebrow="Questions"
          >Ce que demandent les confrères</ea-section-head
        >
        <div class="faq">
          @for (q of faq; track q.q) {
            <details>
              <summary>
                {{ q.q }}
                <span class="sign"><ea-icon name="plus" [size]="14" /></span>
              </summary>
              <div class="faq__body">
                <p [innerHTML]="linkifyBrand(q.a)"></p>
              </div>
            </details>
          }
        </div>
      </div>
    </section>

    <!-- Appel final -------------------------------------------------------- -->
    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Commencer</p>
            <h2>Un coffre Obsidian, un dossier anonymisé, <em>dix minutes.</em></h2>
            <p class="lede" style="margin-top: 0.75rem">
              L’application crée les dossiers système et les tableaux de bord au premier lancement,
              sans toucher à ce qui existe déjà.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.installation"
              >Installer l’application</a
            >
            <a class="btn btn--onDark btn--lg" [href]="links.code" rel="noopener">
              Lire le code <ea-icon name="external" [size]="15" />
            </a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class HomePage {
  protected readonly ROUTES = ROUTES;
  protected readonly links = LINKS;

  protected readonly pillars = [
    {
      tag: 'Sécurité',
      title: 'Des garde-fous écrits',
      text: 'L’assistant est cantonné au bac à sable et à la documentation par des règles de permission. Il ne peut pas ouvrir les vrais dossiers.',
      more: 'Les garde-fous',
      route: ROUTES.assistant,
      fragment: 'garde-fous',
    },
    {
      tag: 'Confidentialité',
      title: 'Vos fichiers, votre disque',
      text: 'Aucun serveur Alex ne reçoit vos dossiers. Pas de télémétrie, pas de format propriétaire. Le compte alex-app.fr ne sert qu’à la reconnaissance d’écriture sur les PDF et images et à l’accès aux bases Légifrance et Judilibre.',
      more: 'Ce qui sort du poste',
      route: ROUTES.securite,
      fragment: 'sorties',
    },
    {
      tag: 'Contexte',
      title: 'Un assistant qui connaît le cabinet',
      text: 'Dès son démarrage, l’assistant IA sait comment vous organisez vos données et vos dossiers.',
      more: 'L’ingénierie de contexte',
      route: ROUTES.assistant,
      fragment: 'contexte',
    },
    {
      tag: 'Anonymisation',
      title: 'Des jetons à la place des noms',
      text: 'Un clic droit produit une copie anonymisée, en local. Les noms deviennent des jetons stables ; la ré-identification se fait sur confirmation.',
      more: 'Voir l’anonymisation',
      route: ROUTES.assistant,
      fragment: 'anonymisation',
    },
  ];

  protected readonly flow = [
    {
      kind: 'local',
      who: 'Votre poste',
      title: 'Le dossier réel',
      text: 'Actes, pièces numérisées et courriels, en Markdown dans votre coffre.',
    },
    {
      kind: 'local',
      who: 'Votre poste',
      title: 'Ingestion des pièces',
      text: 'Des pièces arrivent par courriel ou se déposent dans un dossier sur votre disque : classées dans l’affaire, référencées, numérisées, formatées, étudiées.',
    },
    {
      kind: 'local',
      who: 'Votre poste',
      title: 'Courriers et actes sur modèles',
      text: 'Vous choisissez le modèle d’acte : l’assignation est entièrement remplie à partir des fiches du dossier, puis exportée en Word ou PDF sur votre papier à en-tête.',
    },
    {
      kind: 'local',
      who: 'Votre poste',
      title: 'Anonymiser',
      text: 'Clic droit sur le dossier. Une copie part dans le bac à sable, les noms remplacés par des jetons.',
    },
    {
      kind: 'ai',
      who: 'Assistant IA',
      title: 'Analyser, rédiger',
      text: 'Critique des conclusions, réponse à l’adversaire, recherche de jurisprudence, sur la copie seulement.',
    },
    {
      kind: 'ai',
      who: 'Légifrance · Judilibre',
      title: 'Vérifier les références',
      text: 'Articles à la date de l’acte, décisions citées. Seules les références partent, jamais le texte.',
    },
    {
      kind: 'human',
      who: 'L’avocat',
      title: 'Relire et ré-identifier',
      text: 'Vous confirmez la liste des notes modifiées. Le retour échoue si l’original a changé entre-temps.',
    },
  ];

  protected readonly cabinet = [
    {
      icon: 'clock',
      title: 'Délais calculés, jamais présumés',
      text: 'Articles 641 et 642 du CPC, jours fériés. Chaque date calculée reste « à vérifier » jusqu’à la confirmation.',
    },
    {
      icon: 'hash',
      title: 'Pièces du courriel et du bureau, bordereaux sûrs',
      text: 'Pièces jointes et scans versés au dossier en un clic, avec date et empreinte SHA-256. Chaque bordereau les numérote ; un numéro communiqué n’est jamais réattribué.',
    },
    {
      icon: 'wand',
      title: 'Actes rédigés depuis vos modèles',
      text: 'Identité du client et de l’adversaire tirée des fiches, puis export Word ou PDF sur le papier à en-tête du cabinet.',
    },
    {
      icon: 'database',
      title: 'Temps passé, factures, règlements',
      text: 'Temps saisi au dixième d’heure, factures électroniques (Factur-X) numérotées sans trou et figées à l’émission, règlements imputés et relances.',
    },
    {
      icon: 'bell',
      title: 'Rappels, agenda, Outlook',
      text: 'Rappels à J-1 et le jour même, export automatique dans votre calendrier habituel, calendrier Outlook dédié sous Windows.',
    },
  ];

  protected readonly egress = [
    {
      icon: 'landmark',
      title: 'Légifrance, Judilibre',
      text: 'Recherches de l’assistant via mcp.alex-app.fr : des références et des questions de droit, jamais le contenu du dossier.',
    },
    {
      icon: 'scan',
      title: 'Reconnaissance d’écriture',
      text: 'Le seul PDF ou la seule image que vous choisissez de numériser part vers ocr.alex-app.fr.',
    },
    {
      icon: 'mail',
      title: 'Votre messagerie',
      text: 'Votre serveur IMAP/SMTP ou Outlook. L’application n’envoie jamais rien d’elle-même.',
    },
    {
      icon: 'globe',
      title: 'Service-Public.fr',
      text: 'Un nom de juridiction ou un numéro de département, pour trouver un tribunal.',
    },
  ];

  protected readonly faq = FAQ;
  protected readonly linkifyBrand = linkifyBrand;
}
