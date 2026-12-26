/// <reference types="vitest" />

import { request as httpRequest } from 'node:http';

import { defineConfig, type Plugin } from 'vite';
import analog from '@analogjs/platform';
import angular from '@analogjs/vite-plugin-angular';
import nitro from '@analogjs/vite-plugin-nitro';

import { PRERENDER_ROUTES } from './src/app/routes.ts';
import { setCanonical } from './src/app/seo.ts';

/**
 * `npm start` against a local API (`docker compose up -d db api`, or `./mvnw spring-boot:run` with
 * ALEX_API_PROXY=http://127.0.0.1:8080): same /api path as production, where the edge Caddy routes
 * www.alex-app.fr/api/* to the API container.
 *
 * A plain `server.proxy` is not enough: the nitro plugin's dev middleware intercepts /api/* (server
 * functions) before Vite installs its proxy. This middleware is registered first — its plugin sits
 * before nitro() below — and forwards /api/* to the local API, cookies and headers included.
 */
function apiDevProxy(): Plugin {
  return {
    name: 'alex-api-dev-proxy',
    apply: 'serve',
    configureServer(server) {
      const target = new URL(process.env['ALEX_API_PROXY'] ?? 'http://127.0.0.1:8095');
      server.middlewares.use((req, res, next) => {
        if (!req.url?.startsWith('/api/')) return next();
        const upstream = httpRequest(
          {
            hostname: target.hostname,
            port: target.port,
            path: req.url,
            method: req.method,
            headers: { ...req.headers, host: target.host },
          },
          (answer) => {
            res.writeHead(answer.statusCode ?? 502, answer.headers);
            answer.pipe(res);
          },
        );
        upstream.on('error', () => {
          if (res.headersSent) return res.end();
          res.statusCode = 502;
          res.end('Local API unreachable — is it running? (ALEX_API_PROXY)');
        });
        req.pipe(upstream);
      });
    },
  };
}

// https://analogjs.org/docs
export default defineConfig(({ mode }) => ({
  build: {
    target: ['es2022'],
  },
  resolve: {
    mainFields: ['module'],
  },
  server: {
    port: 4200,
  },
  plugins: [
    // Before nitro(): its dev middleware would otherwise swallow /api/* (see apiDevProxy).
    apiDevProxy(),
    // File-based routes (src/app/pages/*.page.ts) and Markdown content (src/content/ressources).
    // A highlighter is required: without one, @analogjs/content stays external to the SSR bundle, loads its
    // own @angular/core, and the resources pages pre-render empty (NG0203).
    //
    // `prerender` doit être passé à analog(), pas à nitro() : le plugin nitro lit ses options
    // (routes, postRenderingHooks, sitemap) dans les options d'analog(). Passé à nitro(), seul
    // le tableau de routes survivait (fusion Nitro) — sitemap et hooks étaient ignorés.
    // `routes` reste un tableau résolu : la config Nitro est sérialisée, une fonction ne survit pas.
    // setCanonical réécrit la canonical d'index.html vers l'URL de chaque page pré-rendue ;
    // le sitemap est généré en postbuild (scripts/generate-sitemap.ts), filtré des pages noindex.
    analog({
      content: { highlighter: 'prism' },
      prerender: {
        routes: PRERENDER_ROUTES,
        postRenderingHooks: [setCanonical],
      },
    }),
    angular(),
    // SSR + static pre-rendering are Nitro's job. Without this plugin (Analog 3 on Vite 8) `vite build`
    // only produces the client; the Dockerfile expects dist/analog/public (one page per folder).
    nitro({
      ssr: true,
      static: true,
    }),
  ],
  test: {
    globals: true,
    environment: 'jsdom',
    setupFiles: ['src/test-setup.ts'],
    include: ['**/*.spec.ts'],
    reporters: ['default'],
  },
  define: {
    'import.meta.vitest': mode !== 'production',
  },
}));
