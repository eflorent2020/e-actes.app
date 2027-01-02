import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { AnonDemo } from '../ui/anon-demo';
import { EaIcon } from '../ui/icon';
import { PageHero, SectionHead } from '../ui/page-hero';
import { LINKS } from '../content/site';
import { pageMeta } from '../content/page-meta';
import { ROUTES } from '../routes';

const TITLE = 'IA juridique pour avocats : recherche et rédaction · alex-app.fr';
const DESCRIPTION =
  'L’IA juridique d’alex-app.fr : anonymisation locale du dossier, recherche dans Légifrance et Judilibre, modèles Mistral en Europe, garde-fous écrits.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.assistant),
};

@Component({
  selector: 'ea-assistant-ia',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, EaIcon, PageHero, SectionHead, AnonDemo],
  template: `
    <ea-page-hero eyebrow="L’IA juridique d’alex-app.fr">
      <span heading>Un assistant qui connaît le cabinet, <em>pas vos clients</em></span>
      <span lede>
        Recherche juridique, rédaction, relecture : la qualité d’un assistant IA dépend des
        informations qu’il a. alex-app.fr anonymise le dossier que vous êtes en train de travailler
        et le présente dans son ensemble à l’assistant dans un format optimisé et intelligible à
        lui. L’application borne ce qu’il peut lire et écrire tout en maximisant son contexte.
      </span>
    </ea-page-hero>

    <nav class="section--tight" aria-label="Sur cette page">
      <div class="wrap">
        <ul class="chips">
          @for (a of anchors; track a.id) {
            <li>
              <a class="chip" [routerLink]="[]" [fragment]="a.id">
                <ea-icon [name]="a.icon" [size]="14" /> {{ a.label }}
              </a>
            </li>
          }
        </ul>
      </div>
    </nav>

    <!-- 1. Contexte ------------------------------------------------------------ -->
    <section
      id="contexte"
      class="section"
      style="padding-block-start: 1rem"
      aria-labelledby="contexte-h"
    >
      <div class="wrap">
        <div class="feature">
          <div>
            <p class="eyebrow">01 · Ingénierie de contexte</p>
            <h2 class="feature__title" id="contexte-h">
              Le cabinet, <em>écrit pour la machine</em>
            </h2>
            <p class="lede">
              Notre métier n’est pas de créer le meilleur modèle d’IA, mais de donner aux meilleurs
              tout ce qu’ils doivent savoir : votre dossier, le droit en vigueur, les règles du
              cabinet. C’est l’<strong>ingénierie de contexte</strong>.
            </p>
            <p>
              Un assistant générique ignore vos conventions. L’application tient à jour, à la racine
              du coffre, un fichier d’instructions que l’assistant lira avant toute chose.
              (AGENTS.md)
            </p>
            <ul class="feature__points">
              <li>
                <ea-icon name="contract" [size]="20" />
                <div>
                  <h3>AGENTS.md</h3>
                  <p>
                    Les règles du cabinet, l’arborescence des dossiers, le schéma des propriétés.
                    L’assistant sait dès le premier message où trouver un bordereau et ce qu’il n’a
                    pas le droit de faire.
                  </p>
                </div>
              </li>
              <li>
                <ea-icon name="layers" [size]="20" />
                <div>
                  <h3>Tout est une note typée</h3>
                  <p>
                    Dossier, procédure, acte, pièce, délai, audience, personne : des propriétés
                    contrôlées par un schéma. L’assistant lit une structure, pas un amas de PDF.
                  </p>
                </div>
              </li>
              <li>
                <ea-icon name="scan" [size]="20" />
                <div>
                  <h3>Des pièces lisibles</h3>
                  <p>
                    L’OCR transforme les scans en texte Markdown dans la note de la pièce :
                    cherchable par vous, lisible par l’assistant.
                  </p>
                </div>
              </li>
            </ul>
          </div>

          <div class="feature__aside">
            <figure class="code">
              <figcaption class="code__bar">
                AGENTS.md <span class="code__lang">extrait</span>
              </figcaption>
              <pre tabindex="0" aria-label="Extrait d’AGENTS.md"><code>{{ agents }}</code></pre>
            </figure>
          </div>
        </div>
      </div>
    </section>

    <!-- 2. Anonymisation ------------------------------------------------- -->
    <section id="anonymisation" class="band section" aria-labelledby="anon-h">
      <div class="wrap">
        <div class="feature feature--reverse">
          <div>
            <p class="eyebrow">02 · Anonymisation</p>
            <h2 class="feature__title" id="anon-h">Un clic droit, <em>une copie sans nom</em></h2>
            <p class="lede">
              Clic droit sur un dossier, <span class="cmd">Anonymiser</span> : une copie part dans
              <span class="path">Bac à sable/</span>. L’assistant y travaille sans voir le nom de
              vos clients.
            </p>
            <ul class="feature__points">
              <li>
                <ea-icon name="tag" [size]="20" />
                <div>
                  <h3>Des jetons stables</h3>
                  <p>
                    Jean DUPONT devient <code>JDU_1</code>, partout dans le dossier. L’assistant
                    suit qui fait quoi sans savoir qui est qui.
                  </p>
                </div>
              </li>
              <li>
                <ea-icon name="scales" [size]="20" />
                <div>
                  <h3>Le droit reste lisible</h3>
                  <p>
                    Dates, juridictions, montants et numéro de dossier sont conservés : sans eux,
                    pas de calcul de délai ni d’analyse.
                  </p>
                </div>
              </li>
              <li>
                <ea-icon name="refresh" [size]="20" />
                <div>
                  <h3>Désanonymiser, sous contrôle</h3>
                  <p>
                    Le travail revient dans le dossier réel après votre confirmation, et seulement
                    si l’original n’a pas changé entre-temps.
                  </p>
                </div>
              </li>
            </ul>
          </div>
          <div class="feature__aside">
            <ea-anon-demo />
            <div class="callout callout--warn">
              <ea-icon name="alert" [size]="18" />
              <div>
                Seuls les <strong>noms de personnes</strong> sont remplacés. Si une adresse ou un
                fait singulier suffit à reconnaître votre client, relisez la copie avant de lancer
                l’assistant.
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- 3. Garde-fous ---------------------------------------------------- -->
    <section id="garde-fous" class="section" aria-labelledby="gf-h">
      <div class="wrap">
        <ea-section-head
          headingId="gf-h"
          eyebrow="03 · Garde-fous"
          text="Ce que l’assistant peut faire est fixé par des règles de permission, pas par sa bonne volonté."
        >
          Un périmètre, <em>pas une consigne</em>
        </ea-section-head>

        <div class="grid grid--2">
          <article class="card">
            <div class="card__icon"><ea-icon name="check" [size]="22" /></div>
            <h3>L’assistant peut</h3>
            <ul class="card__list">
              @for (c of can; track c) {
                <li>
                  <ea-icon name="check" [size]="16" /><span>{{ c }}</span>
                </li>
              }
            </ul>
          </article>
          <article class="card">
            <div class="card__icon card__icon--accent"><ea-icon name="cross" [size]="22" /></div>
            <h3>L’assistant ne peut pas</h3>
            <ul class="card__list">
              @for (c of cannot; track c) {
                <li>
                  <ea-icon name="cross" [size]="16" style="color: var(--accent-ink)" /><span>{{
                    c
                  }}</span>
                </li>
              }
            </ul>
          </article>
        </div>
      </div>
    </section>

    <!-- 4. Compétences et sources ------------------------------------------- -->
    <section id="competences" class="band band--ink section" aria-labelledby="comp-h">
      <div class="wrap">
        <ea-section-head
          headingId="comp-h"
          eyebrow="04 · Compétences et sources"
          text="L’assistant ne cite pas le droit de mémoire : il interroge Légifrance et Judilibre, et ses citations sont vérifiées."
        >
          Du droit <em>à la source</em>, et des relectures outillées
        </ea-section-head>

        <div class="grid grid--3">
          @for (s of skills; track s.title) {
            <article class="card">
              <div class="card__icon"><ea-icon [name]="s.icon" [size]="22" /></div>
              <h3>{{ s.title }}</h3>
              <p>{{ s.text }}</p>
            </article>
          }
        </div>

        <p class="perimeter">
          <ea-icon name="info" [size]="16" />
          L’assistant interroge le droit par le serveur MCP
          <span class="path">mcp.alex-app.fr/mcp</span>, avec votre compte alex-app.fr. Seules des
          références et des questions de droit y partent ; le serveur ne les stocke pas.
          <a [routerLink]="ROUTES.ressources + '/qu-est-ce-qu-un-serveur-mcp'"
            >Qu’est-ce qu’un serveur MCP ?</a
          >
        </p>
      </div>
    </section>

    <!-- 5. Pas à pas ----------------------------------------------------------- -->
    <section class="section" aria-labelledby="pas-h">
      <div class="wrap wrap--narrow">
        <ea-section-head headingId="pas-h" eyebrow="05 · En pratique">
          Critiquer des conclusions avant dépôt
        </ea-section-head>
        <ol class="steps">
          @for (s of practice; track s.title) {
            <li>
              <div>
                <h3>{{ s.title }}</h3>
                <p>{{ s.text }}</p>
              </div>
            </li>
          }
        </ol>
        <p style="margin-top: 2.25rem" class="cluster">
          <a class="btn btn--primary" [routerLink]="ROUTES.installation">
            Installer l’application <ea-icon name="arrow-right" [size]="16" />
          </a>
          <a class="btn btn--secondary" [routerLink]="ROUTES.securite">Sécurité et secret</a>
        </p>
      </div>
    </section>
  `,
})
export default class AssistantIaPage {
  protected readonly ROUTES = ROUTES;
  protected readonly links = LINKS;

  protected readonly anchors = [
    { id: 'contexte', label: 'Contexte', icon: 'contract' },
    { id: 'anonymisation', label: 'Anonymisation', icon: 'mask' },
    { id: 'garde-fous', label: 'Garde-fous', icon: 'shield' },
    { id: 'competences', label: 'Compétences et sources', icon: 'book-open' },
  ];

  protected readonly agents = `# Règles du cabinet

- Ne jamais modifier un acte déposé.
- Ne jamais renuméroter une pièce : un numéro
  communiqué n'est jamais réattribué.
- Ne jamais inventer une jurisprudence :
  citer une décision vérifiée dans Judilibre.
- Secret professionnel : travailler dans
  « Bac à sable/ » uniquement.

# Organisation du coffre

00 A classer/        pièces et courriels à ranger
Bac à sable/         copies anonymisées
60 Documentation/    jurisprudence, modèles
70 Archives/`;

  protected readonly can = [
    'Lire et écrire dans le bac à sable anonymisé.',
    'Lire la documentation du cabinet : notes de jurisprudence, modèles d’actes.',
    'Interroger Légifrance et Judilibre par le serveur MCP mcp.alex-app.fr.',
    'Déposer son analyse sous forme de note dans le dossier Notes/ de la copie.',
  ];

  protected readonly cannot = [
    'Ouvrir les dossiers réels et leurs pièces.',
    'Déchiffrer le dictionnaire de ré-identification : il faut votre mot de passe.',
    'Réécrire le dossier réel : c’est vous qui désanonymisez, après confirmation.',
    'Envoyer un courriel : l’application prépare, vous envoyez.',
  ];

  protected readonly skills = [
    {
      icon: 'pen',
      title: 'Critique de conclusions',
      text: 'Structure, références, jurisprudence contraire ou plus récente, cohérence avec le bordereau et les délais. Avant dépôt, ou pour préparer la réponse à l’adversaire.',
    },
    {
      icon: 'seal',
      title: 'Vérification des références',
      text: 'Articles de code contrôlés dans leur version en vigueur à la date de l’acte. Décisions citées recherchées dans Judilibre, écarts de chambre ou de date signalés.',
    },
    {
      icon: 'landmark',
      title: 'Jurisprudence ciblée',
      text: 'Textes de Légifrance cherchés par mots-clés, décisions rendues au visa d’un article, jurisprudence pertinente et récente sur une question.',
    },
  ];

  protected readonly practice = [
    {
      title: 'Anonymiser le dossier',
      text: 'Clic droit sur le dossier, Anonymiser. Choisissez un mot de passe pour le dictionnaire. Relisez la copie dans le bac à sable.',
    },
    {
      title: 'Lancer la compétence',
      text: 'Dans le volet de l’assistant, demandez la critique des conclusions. L’assistant lit l’acte, le bordereau et les délais de la copie, interroge Légifrance et Judilibre.',
    },
    {
      title: 'Lire le rapport',
      text: 'Le résultat est une note dans le dossier Notes/ de la copie : points faibles, références à corriger, jurisprudence à ajouter.',
    },
    {
      title: 'Vérifier les références',
      text: 'Clic droit sur l’acte, Vérifier les références juridiques : un second rapport, produit par l’application elle-même et non par l’IA.',
    },
    {
      title: 'Rapatrier, si vous le décidez',
      text: 'Désanonymiser renvoie les notes modifiées vers le dossier réel, après confirmation de la liste et si l’original n’a pas bougé.',
    },
  ];
}
