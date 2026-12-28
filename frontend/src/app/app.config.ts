import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { withComponentInputBinding, withInMemoryScrolling } from '@angular/router';
import { provideClientHydration, withEventReplay } from '@angular/platform-browser';
import { provideFileRouter } from '@analogjs/router';
import { provideContent, withMarkdownRenderer } from '@analogjs/content';

import { mfaInterceptor } from './api/mfa.interceptor';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideFileRouter(
      withComponentInputBinding(),
      // Les ancres (#pieces, #modeles, #sorties…) servent la navigation des pages longues.
      withInMemoryScrolling({ anchorScrolling: 'enabled', scrollPositionRestoration: 'enabled' }),
    ),
    // Ressources : Markdown de src/content/ressources, rendu au pré-rendu.
    provideContent(withMarkdownRenderer()),
    // The API is same-origin: HttpClient calls go to /api/... (edge Caddy in production, Vite proxy in dev).
    // Second facteur des admins : retour à l'étape « code » ou à l'inscription (src/app/api/mfa.interceptor.ts).
    provideHttpClient(withFetch(), withInterceptors([mfaInterceptor])),
    provideClientHydration(withEventReplay()),
  ],
};
