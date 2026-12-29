import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { PageHero } from '../ui/page-hero';
import { EDITOR, LINKS } from '../content/site';
import { pageMeta } from '../content/page-meta';
import { ROUTES } from '../routes';

const TITLE = 'Politique de confidentialité · alex-app.fr';
const DESCRIPTION =
  'Les données personnelles traitées par le site www.alex-app.fr et par l’application alex-app.fr.';

export const routeMeta: RouteMeta = {
  title: TITLE,
  meta: pageMeta(TITLE, DESCRIPTION, ROUTES.confidentialite),
};

@Component({
  selector: 'ea-confidentialite',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [PageHero, RouterLink],
  template: `
    <ea-page-hero eyebrow="Données personnelles">
      <span heading>Politique de confidentialité</span>
      <span lede>Ce que ce site et l’application font de vos données, au sens du RGPD.</span>
    </ea-page-hero>

    <div class="wrap legal">
      <section>
        <h2>Ce site</h2>
        <p>
          www.alex-app.fr est un site statique. Il ne dépose aucun cookie, ne diffuse aucune
          publicité et auto-héberge ses polices.
        </p>
        <p>
          La mesure d’audience utilise
          <a href="https://simpleanalytics.com/privacy-policy" rel="noopener">Simple Analytics</a>,
          un service respectueux de la vie privée : il compte les pages consultées et leur
          provenance, sans cookie, sans identifiant et sans données personnelles — l’adresse IP
          n’est pas conservée, et les paramètres d’URL autres que UTM et <code>ref</code> sont
          ignorés (les jetons des liens de compte ne sont jamais collectés). L’éditeur documente
          sa <a href="https://www.simpleanalytics.com/gdpr-compliance" rel="noopener">conformité RGPD</a>.
        </p>
        <p>Le serveur ne tient aucun journal des visites : ni adresse IP, ni page consultée.</p>
      </section>

      <section>
        <h2>L’application</h2>
        <p>
          L’application s’exécute sur votre ordinateur. Vos dossiers restent dans votre coffre
          Obsidian ; Alex ne les reçoit pas et n’en est pas responsable de traitement.
          L’application ne transmet aucune télémétrie.
        </p>
        <p>
          Les seuls échanges réseau sont ceux que vous déclenchez, vers le service qui les traite :
          votre messagerie, Service-Public.fr, l’annuaire des entreprises (le SIREN saisi à la
          configuration du cabinet), le service d’OCR ocr.alex-app.fr pour les documents que vous
          choisissez de numériser, et le serveur MCP mcp.alex-app.fr pour les recherches juridiques
          de l’assistant (Légifrance, Judilibre). Le détail est sur la page
          <a [routerLink]="ROUTES.securite" fragment="sorties">Sécurité</a>.
        </p>
      </section>

      <section>
        <h2>Votre compte alex-app.fr</h2>
        <p>
          Il n’y a pas de serveur Alex pour vos dossiers. Un compte est toutefois nécessaire pour
          utiliser le service d’OCR et le serveur MCP : il sert uniquement à en réguler l’accès. Il
          contient votre adresse électronique et les autorisations données à vos appareils, que vous
          pouvez révoquer. Aucun contenu de dossier n’y est associé.
        </p>
      </section>

      <section>
        <h2>Le service d’OCR</h2>
        <p>
          Les documents envoyés à ocr.alex-app.fr sont traités pour en extraire le texte, qui vous
          est renvoyé. Le service ne conserve rien : ni le document, ni le texte reconnu, ni journal
          des requêtes. Il est hébergé chez Scaleway.
        </p>
        <p>
          Pour toute question sur ce traitement, écrivez à
          <a [href]="'mailto:' + links.mail.privacy">{{ links.mail.privacy }}</a>.
        </p>
      </section>

      <section>
        <h2>L’assistance à distance</h2>
        <p>
          Sur votre demande seulement (Mon compte → Aide), un membre de l’équipe alex-app.fr voit
          votre écran pour vous aider, après votre accord explicite ; vous acceptez la connexion et
          pouvez la couper à tout moment. La session passe par notre propre serveur RustDesk, hébergé
          en France, et elle est chiffrée de bout en bout : rien n’est enregistré, ni image ni
          fichier. Nous gardons la trace de chaque session : date, identifiant affiché, motif, membre
          de l’équipe, début et fin.
        </p>
      </section>

      <section>
        <h2>Accord de traitement des données</h2>
        <p>
          Pour la sauvegarde chiffrée, l’OCR, le serveur MCP et l’assistance à distance, alex-app.fr agit comme sous-traitant
          du cabinet au sens de l’article 28 du RGPD. Les engagements correspondants et la liste de
          nos sous-traitants figurent dans
          <a [routerLink]="[ROUTES.ressources, 'accord-de-traitement-des-donnees']"
            >l’accord de traitement des données (DPA)</a
          >.
        </p>
      </section>

      <section>
        <h2>Vos droits</h2>
        <p>
          Accès, rectification, effacement, limitation, opposition et portabilité :
          <a [href]="'mailto:' + links.mail.privacy">{{ links.mail.privacy }}</a>. Responsable :
          {{ editor.name }}, {{ editor.address }}. Vous pouvez saisir la CNIL (www.cnil.fr).
        </p>
      </section>
    </div>
  `,
})
export default class ConfidentialitePage {
  protected readonly ROUTES = ROUTES;
  protected readonly editor = EDITOR;
  protected readonly links = LINKS;
}
