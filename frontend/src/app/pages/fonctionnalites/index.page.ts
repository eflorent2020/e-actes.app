import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { EaIcon } from '../../ui/icon';
import { PageHero, SectionHead } from '../../ui/page-hero';
import { ActeMock } from '../../ui/acte-mock';
import { DocMock } from '../../ui/doc-mock';
import { BordereauMock, ClasserMock, MailMock } from '../../ui/pieces-mocks';
import { VaultMock } from '../../ui/vault-mock';
import { ROUTES } from '../../routes';

export const routeMeta: RouteMeta = {
  title:
    'Fonctionnalités : pièces, bordereaux, courriels, modèles d’actes, Word et PDF · e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Dossiers et procédures, pièces versées depuis la messagerie ou le bureau, bordereaux numérotés, délais des articles 641 et 642 du CPC, audiences, rappels, agenda, Outlook, correspondance IMAP, OCR, génération d’actes depuis vos modèles et mise en page avec le modèle Word du cabinet.',
    },
  ],
};

interface Group {
  id: string;
  eyebrow: string;
  title: string;
  items: { icon: string; title: string; text: string }[];
}

@Component({
  selector: 'ea-fonctionnalites',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    EaIcon,
    PageHero,
    SectionHead,
    VaultMock,
    ActeMock,
    DocMock,
    ClasserMock,
    BordereauMock,
    MailMock,
  ],
  template: `
    <ea-page-hero eyebrow="Fonctionnalités">
      <span heading>La pratique du cabinet, <em>dans Obsidian</em></span>
      <span lede>
        Tous vos actes, documentations, pièces, correspondances, rangés en un seul endroit. Ingérés
        directement depuis votre boîte mail ou par un dossier, et automatiquement convertibles. Les
        propriétés d’un dossier ou d’un client centralisées à côté de leurs Quid, de l’agenda, la
        facturation, les modèles d’actes et de correspondances. Tableaux de bord et factures
        électroniques.
      </span>
    </ea-page-hero>

    <nav class="section--tight" style="padding-block-end: 0" aria-label="Sur cette page">
      <div class="wrap">
        <ul class="chips">
          @for (a of anchors; track a.label) {
            <li>
              <a class="chip" [routerLink]="a.path" [fragment]="a.fragment">
                <ea-icon [name]="a.icon" [size]="14" /> {{ a.label }}
              </a>
            </li>
          }
        </ul>
      </div>
    </nav>

    <section class="section">
      <div class="wrap">
        <div class="feature">
          <div>
            <p class="eyebrow">Un coffre, une arborescence</p>
            <h2 class="feature__title">Chaque dossier, <em>un dossier</em>.</h2>
            <p class="lede">
              Un dossier par affaire (« 2026-014 Client c. Adversaire »), plusieurs procédures par
              dossier, chacune avec son numéro RG : référé, fond, appel, exécution. Les actes sont
              rangés sous leur procédure.
            </p>
            <ul class="ticks" style="margin-top: 1.5rem">
              <li>
                <ea-icon name="check" [size]="18" />
                <span
                  >Au premier lancement, les dossiers système et les tableaux de bord sont créés
                  s’ils manquent. Rien d’existant n’est modifié.</span
                >
              </li>
              <li>
                <ea-icon name="check" [size]="18" />
                <span
                  >Chaque note est contrôlée par un schéma ; les anomalies s’affichent dans un
                  bandeau, avec une correction en un clic.</span
                >
              </li>
              <li>
                <ea-icon name="check" [size]="18" />
                <span
                  >Recherche de dossier, bouton « nouveau dossier », filtre « dossier ouvert » dans
                  l’explorateur.</span
                >
              </li>
            </ul>
          </div>
          <div class="feature__aside"><ea-vault-mock /></div>
        </div>
      </div>
    </section>

    <!-- Pièces : courriel, bureau, bordereau --------------------------------- -->
    <section id="pieces" class="band section" aria-labelledby="pieces-h">
      <div class="wrap">
        <ea-section-head
          headingId="pieces-h"
          eyebrow="Pièces et bordereaux"
          text="Les pièces arrivent par la messagerie ou le bureau, et passent par A classer avant d’être rangées dans le dossier. Pour un acte vous pouvez associer et construire un bordereau des pièces choisies parmi l’ensemble des pièces du dossier, vous pourrez ainsi produire et déposer un dossier organisé."
        >
          Du courriel au bordereau, <em>sans ressaisie</em>
        </ea-section-head>

        <div class="grid grid--3">
          @for (e of entrees; track e.title) {
            <article class="card">
              <div class="card__icon"><ea-icon [name]="e.icon" [size]="22" /></div>
              <h3>{{ e.title }}</h3>
              <p [innerHTML]="e.text"></p>
            </article>
          }
        </div>

        <div class="feature" style="margin-top: clamp(3rem, 6vw, 4.5rem)">
          <div>
            <p class="eyebrow">Classer</p>
            <h3 class="feature__title">Le dossier <em>reconnu</em>, les pièces cochées</h3>
            <p class="lede">
              Clic droit sur un courriel importé, « Classer dans un dossier… ». L’application
              reconnaît l’expéditeur dans les fiches du dossier et vous propose le bon dossier ;
              vous cochez les pièces jointes à verser.
            </p>
            <ul class="feature__points">
              @for (f of classer; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h4>{{ f.title }}</h4>
                    <p [innerHTML]="f.text"></p>
                  </div>
                </li>
              }
            </ul>
          </div>
          <div class="feature__aside"><ea-classer-mock /></div>
        </div>

        <div class="feature feature--reverse" style="margin-top: clamp(3rem, 6vw, 4.5rem)">
          <div>
            <p class="eyebrow">Communiquer</p>
            <h3 class="feature__title">Un bordereau <em>qui ne se trompe pas</em></h3>
            <p class="lede">
              Sur l’acte, « Communiquer des pièces… » : choisissez les pièces du dossier,
              l’application les numérote et écrit le bordereau de l’acte.
            </p>
            <ul class="feature__points">
              @for (f of bordereau; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h4>{{ f.title }}</h4>
                    <p [innerHTML]="f.text"></p>
                  </div>
                </li>
              }
            </ul>
          </div>
          <div class="feature__aside"><ea-bordereau-mock /></div>
        </div>
      </div>
    </section>

    <!-- Courrier ------------------------------------------------------------ -->
    <section id="courrier" class="section" aria-labelledby="courrier-h">
      <div class="wrap">
        <div class="feature">
          <div>
            <p class="eyebrow">Courriels et courrier</p>
            <h2 class="feature__title" id="courrier-h">
              Votre messagerie, <em>rangée par dossier</em>
            </h2>
            <p class="lede">
              Outlook sous Windows, ou n’importe quelle messagerie IMAP/SMTP (OVH, Gandi,
              Infomaniak, Gmail…). L’application importe et prépare ; c’est toujours vous qui
              cliquez sur Envoyer.
            </p>
            <ul class="feature__points">
              @for (f of courrier; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h4>{{ f.title }}</h4>
                    <p [innerHTML]="f.text"></p>
                  </div>
                </li>
              }
            </ul>
          </div>
          <div class="feature__aside"><ea-mail-mock /></div>
        </div>
      </div>
    </section>

    <!-- Modèles d'actes et mise en page ---------------------------------- -->
    <section id="modeles" class="band section" aria-labelledby="modeles-h">
      <div class="wrap">
        <ea-section-head
          headingId="modeles-h"
          eyebrow="Modèles d’actes et mise en page"
          text="Deux modèles, deux rôles. Le modèle d’acte donne le texte, rempli depuis les fiches du dossier. Le modèle de présentation, un fichier Word du cabinet, donne la mise en page. Le PDF sort du Word, avec les outils déjà installés sur le poste."
        >
          Du modèle à l’acte, <em>du Word au PDF</em>
        </ea-section-head>

        <ol class="chain" aria-label="De la fiche au document">
          @for (c of chain; track c.label; let last = $last) {
            <li>
              <span class="chip" [class.chip--brand]="last"
                ><ea-icon [name]="c.icon" [size]="14" /> {{ c.label }}</span
              >
            </li>
          }
        </ol>

        <div class="feature" style="margin-top: clamp(2rem, 4vw, 3rem)">
          <div>
            <p class="eyebrow">1 · Le modèle d’acte</p>
            <h3 class="feature__title">L’acte rédigé <em>en un clic</em></h3>
            <p class="lede">
              Ouvrez l’acte, cliquez sur la baguette, choisissez un modèle du cabinet : le corps de
              l’acte est rédigé avec l’identité du client et de la partie adverse.
            </p>
            <ul class="feature__points">
              @for (f of acte; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h4>{{ f.title }}</h4>
                    <p [innerHTML]="f.text"></p>
                  </div>
                </li>
              }
            </ul>
          </div>
          <div class="feature__aside"><ea-acte-mock /></div>
        </div>

        <div class="feature feature--reverse" style="margin-top: clamp(3rem, 6vw, 4.5rem)">
          <div>
            <p class="eyebrow">2 · Le modèle de présentation</p>
            <h3 class="feature__title">Votre papier à en‑tête, <em>sans retouche</em></h3>
            <p class="lede">
              À l’export, l’acte prend la mise en page d’un fichier Word du cabinet : en-tête, pied
              de page, marges, polices et styles. Vous la changez dans Word, jamais dans
              l’application.
            </p>
            <ul class="feature__points">
              @for (f of presentation; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h4>{{ f.title }}</h4>
                    <p [innerHTML]="f.text"></p>
                  </div>
                </li>
              }
            </ul>
          </div>
          <div class="feature__aside"><ea-doc-mock /></div>
        </div>

        <div class="feature" style="margin-top: clamp(3rem, 6vw, 4.5rem)">
          <div>
            <p class="eyebrow">3 · Du Word au PDF</p>
            <h3 class="feature__title">Le PDF, <em>fidèle au Word</em></h3>
            <p class="lede">
              Icône PDF sur la note d’acte : même choix de présentation, puis
              <code>&lt;acte&gt; (projet).pdf</code> dans le dossier de l’acte. L’application prend
              le premier outil disponible sur le poste et vous dit lequel a servi.
            </p>
            <ul class="feature__points">
              @for (f of pdf; track f.title) {
                <li>
                  <ea-icon [name]="f.icon" [size]="20" />
                  <div>
                    <h4>{{ f.title }}</h4>
                    <p [innerHTML]="f.text"></p>
                  </div>
                </li>
              }
            </ul>
          </div>
          <div class="feature__aside">
            <ol class="cascade" aria-label="Outils utilisés pour le PDF, dans l’ordre">
              @for (c of cascade; track c.tool) {
                <li>
                  <span class="cascade__rank">{{ $index + 1 }}</span>
                  <div>
                    <p class="cascade__tool">
                      {{ c.tool }}
                      <span
                        class="chip chip--sm"
                        [class.chip--ok]="$index < 2"
                        [class.chip--accent]="$index === 2"
                        >{{ c.result }}</span
                      >
                    </p>
                    <p>{{ c.text }}</p>
                  </div>
                </li>
              }
            </ol>
          </div>
        </div>
      </div>
    </section>

    @for (g of groups; track g.id; let odd = $odd) {
      <section [id]="g.id" class="section" [class.band]="odd" [attr.aria-labelledby]="g.id + '-h'">
        <div class="wrap">
          <ea-section-head [headingId]="g.id + '-h'" [eyebrow]="g.eyebrow">{{
            g.title
          }}</ea-section-head>
          <div
            class="grid"
            [class.grid--pairs]="g.items.length === 4"
            [class.grid--3]="g.items.length !== 4"
          >
            @for (f of g.items; track f.title) {
              <article class="card">
                <div class="card__icon"><ea-icon [name]="f.icon" [size]="22" /></div>
                <h3>{{ f.title }}</h3>
                <p>{{ f.text }}</p>
              </article>
            }
          </div>
        </div>
      </section>
    }

    <!-- Facturation : sous-page ---------------------------------------------- -->
    <section id="facturation" class="section" aria-labelledby="facturation-h">
      <div class="wrap">
        <a
          class="card card--link card--accent facturation-teaser"
          [routerLink]="ROUTES.facturation"
        >
          <div>
            <p class="eyebrow">Temps, facturation, règlements</p>
            <h2 id="facturation-h">Du temps passé à la facture réglée, <em>dans le dossier</em></h2>
            <p>
              Temps saisi au dixième d’heure, factures Facture électronique (Factur-X) numérotées
              sans trou et figées à l’émission, avoirs, provisions, règlements imputés, relances et
              livre des recettes.
            </p>
          </div>
          <span class="textlink"
            >La facturation en détail <ea-icon name="arrow-right" [size]="16"
          /></span>
        </a>
      </div>
    </section>

    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Et l’IA ?</p>
            <h2>Tout cela devient <em>du contexte</em> pour l’assistant.</h2>
            <p class="lede" style="margin-top: 0.75rem">
              Parce que tout est note typée, l’assistant lit vos délais, bordereaux et procédures
              comme vous : sur une copie anonymisée.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.assistant">Le workflow IA</a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class FonctionnalitesPage {
  protected readonly ROUTES = ROUTES;

  protected readonly anchors = [
    { label: 'Dossiers', icon: 'folder', path: ROUTES.fonctionnalites, fragment: undefined },
    {
      label: 'Pièces et bordereaux',
      icon: 'hash',
      path: ROUTES.fonctionnalites,
      fragment: 'pieces',
    },
    { label: 'Courriels', icon: 'mail', path: ROUTES.fonctionnalites, fragment: 'courrier' },
    {
      label: 'Modèles, Word et PDF',
      icon: 'wand',
      path: ROUTES.fonctionnalites,
      fragment: 'modeles',
    },
    {
      label: 'Délais et audiences',
      icon: 'clock',
      path: ROUTES.fonctionnalites,
      fragment: 'procedure',
    },
    { label: 'Agenda', icon: 'calendar', path: ROUTES.fonctionnalites, fragment: 'agenda' },
    { label: 'Facturation', icon: 'database', path: ROUTES.facturation, fragment: undefined },
  ];

  protected readonly entrees = [
    {
      icon: 'mail',
      title: 'Par la messagerie',
      text: 'Glissez les courriels dans le dossier <span class="path">a_classer</span> de votre messagerie. Un clic sur <span class="path">A classer</span> les importe : le message, l’original <code>.eml</code> ou <code>.msg</code> et toutes les pièces jointes. Jamais deux fois le même.',
    },
    {
      icon: 'inbox',
      title: 'Par le bureau',
      text: 'Déposez scans, PDF, photos ou fichiers d’une clé USB dans le dossier <span class="path">A classer e-actes</span> du bureau, sous-dossiers compris. Chaque fichier devient une pièce à classer ; l’original part dans <span class="path">Importés</span>, rien n’est supprimé.',
    },
    {
      icon: 'refresh',
      title: 'Après coup',
      text: 'Une pièce jointe d’un courriel déjà classé devient une pièce par un clic droit, « Ajouter comme pièce au dossier… ». Le fichier est copié ; l’original reste dans la correspondance.',
    },
  ];

  protected readonly classer = [
    {
      icon: 'users',
      title: 'Dossier suggéré',
      text: 'D’après l’adresse de l’expéditeur, retrouvée dans les fiches liées au dossier : client, avocat adverse, parties adverses, tiers. Les dossiers reconnus passent en tête.',
    },
    {
      icon: 'tag',
      title: 'Notre pièce ou pièce adverse',
      text: 'Pour chaque pièce jointe, avec aperçu des PDF et des images. Les fichiers techniques (<code>winmail.dat</code>, signatures, invitations) ne sont jamais proposés.',
    },
    {
      icon: 'hash',
      title: 'Une pièce qui fait preuve',
      text: 'Date du document, métadonnées (prise de vue, appareil, auteur, coordonnées GPS) et empreinte SHA-256 qui prouve que le fichier n’a pas changé. Puis le texte est reconnu par l’OCR.',
    },
  ];

  protected readonly bordereau = [
    {
      icon: 'lock',
      title: 'Un numéro communiqué ne change plus',
      text: 'Dans une procédure, une pièce déjà communiquée reprend son numéro, verrouillé. Une nouvelle pièce prend le numéro suivant. Un numéro n’est jamais réattribué.',
    },
    {
      icon: 'scales',
      title: 'Deux numérotations',
      text: 'Nos actes et ceux de l’adversaire ont chacun leur suite. Les actes hors procédure (mise en demeure, convention) ont la leur, dans le dossier.',
    },
    {
      icon: 'layers',
      title: 'Une pièce, plusieurs actes',
      text: 'La même pièce peut servir plusieurs actes et plusieurs procédures : la fiche de la pièce les liste, sans copie.',
    },
    {
      icon: 'file',
      title: 'Le bordereau est une note',
      text: 'Un tableau « N° | Pièce » dans <span class="path">Bordereau des pièces.md</span>, créé avec l’acte. C’est lui qui fait foi, et l’assistant y vérifie la cohérence des conclusions.',
    },
  ];

  protected readonly courrier = [
    {
      icon: 'pen',
      title: 'Écrire depuis l’acte ou le dossier',
      text: 'Clic droit sur un acte, « Nouvelle correspondance » : objet pré-rempli (dossier, RG, acte), PDF de l’acte joint si vous le cochez. Courriel ou courrier postal.',
    },
    {
      icon: 'file',
      title: 'Joindre des pièces du dossier',
      text: 'Choisies dans la liste des pièces, ou depuis l’ordinateur. Leur fichier est copié dans le dossier du courriel ; la pièce reste intacte.',
    },
    {
      icon: 'refresh',
      title: 'Répondre dans le fil',
      text: 'Répondre ou Répondre à tous depuis un courriel classé : la réponse se range dans la même conversation, chez vous comme chez le confrère.',
    },
    {
      icon: 'eye',
      title: 'Vous relisez, vous envoyez',
      text: 'Avec Outlook, le message est préparé dans le dossier « A envoyer ». En SMTP, un aperçu montre le message final avant l’envoi. La copie envoyée est rangée dans le dossier.',
    },
  ];

  protected readonly chain = [
    { icon: 'users', label: 'Fiches client et adverse' },
    { icon: 'contract', label: 'Modèle d’acte' },
    { icon: 'file', label: 'Acte (note Markdown)' },
    { icon: 'layers', label: 'Modèle de présentation .docx' },
    { icon: 'file', label: '(projet).docx' },
    { icon: 'download', label: '(projet).pdf' },
  ];

  protected readonly cascade = [
    {
      tool: 'Microsoft Word',
      result: 'identique',
      text: 'Windows ou Mac : le PDF est celui que Word produirait. Sur Mac, autorisez une fois Obsidian à piloter Word.',
    },
    {
      tool: 'LibreOffice',
      result: 'très fidèle',
      text: 'Tous systèmes, détecté seul ; un réglage permet d’indiquer son emplacement.',
    },
    {
      tool: 'Rendu intégré',
      result: 'proche',
      text: 'Sans Word ni LibreOffice : en-tête, pied de page, « Page X sur Y », polices et couleurs du modèle. Une confirmation est demandée avant.',
    },
  ];

  protected readonly pdf = [
    {
      icon: 'refresh',
      title: 'Un relais automatique',
      text: 'Si un outil échoue (Word qui ne répond pas…), le suivant prend le relais, et la notice le signale.',
    },
    {
      icon: 'shield',
      title: 'Jamais à la place de l’original',
      text: 'Le PDF de projet ne remplace jamais le fichier propre de l’acte, la version déposée ou signifiée. La note d’acte n’est pas modifiée.',
    },
  ];

  protected readonly acte = [
    {
      icon: 'wand',
      title: 'La baguette',
      text: 'Sur la note d’acte, ou la commande « Appliquer un modèle à l’acte ». Les propriétés de l’acte sont conservées ; vous confirmez avant que le corps soit remplacé.',
    },
    {
      icon: 'users',
      title: 'Les fiches du dossier',
      text: '<code>{{civilite}}</code>, <code>{{prenom}}</code>, <code>{{nom}}</code>, <code>{{ne_le}}</code>, domicile, naissance, profession, mariage, enfants… Les mêmes avec <code>adverse_</code> pour la partie adverse, plus l’avocat adverse et son barreau.',
    },
    {
      icon: 'calendar',
      title: 'Les accords et les dates',
      text: '« né le » ou « née le » selon la civilité ; dates écrites en toutes lettres (« 1er mars 1985 »).',
    },
    {
      icon: 'alert',
      title: 'Rien d’inventé',
      text: 'Une valeur absente de la fiche reste <code>{{…}}</code> dans l’acte, avec une notice. L’export le signale encore avant de produire le document.',
    },
    {
      icon: 'link',
      title: 'Vos modèles, vos notes',
      text: 'Un modèle est une note de <span class="path">Documentation/Modèles/Actes/</span>. Chaque modèle liste les actes qui en sont issus.',
    },
  ];

  protected readonly presentation = [
    {
      icon: 'layers',
      title: 'Un fichier Word du cabinet',
      text: 'Un <code>.docx</code> ou <code>.dotx</code> dans <span class="path">Documentation/Modèles/Présentations/</span> : en-tête complet en première page, allégé ensuite, pied de page, « Page X sur Y ». Un coffre neuf reçoit <code>Standard.docx</code>, à personnaliser.',
    },
    {
      icon: 'pen',
      title: 'Vos styles Word',
      text: 'Le premier titre centré prend le style Titre ; les autres titres, listes et tableaux prennent Titre 1, Titre 2… du modèle. Plusieurs présentations coexistent : conclusions, courrier, requête.',
    },
    {
      icon: 'file',
      title: 'Word en un clic',
      text: 'Icône Word sur la note d’acte : choix de la présentation, la dernière utilisée en tête. « Sans modèle » donne une page simple (A4, Times 12). Une variable encore vide est signalée avant l’export.',
    },
    {
      icon: 'shield',
      title: 'Un projet, jamais l’original',
      text: 'Le document s’appelle <code>&lt;acte&gt; (projet).docx</code>, dans le dossier de l’acte. Il ne remplace jamais la version déposée ou signifiée.',
    },
  ];

  protected readonly groups: Group[] = [
    {
      id: 'procedure',
      eyebrow: 'Procédure',
      title: 'Délais, audiences, jurisprudence',
      items: [
        {
          icon: 'clock',
          title: 'Délais de procédure',
          text: 'Une note par échéance, calculée depuis le catalogue de délais du cabinet, avec les jours fériés et les articles 641 et 642 du CPC. Marquée « à vérifier » jusqu’à confirmation.',
        },
        {
          icon: 'landmark',
          title: 'Audiences',
          text: 'Une note par audience. Chaque dossier affiche sa prochaine audience, son prochain délai et son plus ancien délai dépassé.',
        },
        {
          icon: 'radar',
          title: 'Tableaux de bord',
          text: 'Agenda, délais, audiences, retards, échéances en période d’alerte : des vues Obsidian Bases prêtes à l’emploi.',
        },
        {
          icon: 'seal',
          title: 'Audit du catalogue',
          text: 'L’application vérifie que la base légale de chaque délai du catalogue est toujours en vigueur sur Légifrance.',
        },
        {
          icon: 'scan',
          title: 'OCR des pièces',
          text: 'Clic droit sur une pièce, ou « Numériser toutes les pièces » du dossier. Le texte reconnu devient du Markdown cherchable, lisible par l’assistant. Les courriels sont convertis sur le poste.',
        },
        {
          icon: 'book',
          title: 'Notes de jurisprudence',
          text: 'Une note par décision dans la documentation : résumé, textes appliqués, texte intégral et commentaires du cabinet.',
        },
      ],
    },
    {
      id: 'agenda',
      eyebrow: 'Rappels et agenda',
      title: 'Ne plus rien laisser passer',
      items: [
        {
          icon: 'bell',
          title: 'Rappels',
          text: 'Par défaut, la veille et le jour même pour un délai, la veille pour une audience. Un délai dépassé est rappelé chaque jour. Réglable.',
        },
        {
          icon: 'calendar',
          title: 'agenda.ics',
          text: 'Régénéré à chaque changement (RFC 5545), avec une alarme par rappel. À importer ou à suivre dans n’importe quel agenda, jusque sur votre téléphone.',
        },
        {
          icon: 'briefcase',
          title: 'Outlook (Windows)',
          text: 'Délais et audiences dans un calendrier Outlook dédié, synchronisé. Les dates se changent dans les notes, jamais dans le calendrier.',
        },
      ],
    },
  ];
}
