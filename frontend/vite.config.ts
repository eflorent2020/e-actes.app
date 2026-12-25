/// <reference types="vitest" />

import { request as httpRequest } from 'node:http';

import { defineConfig, type Plugin } from 'vite';
import analog from '@analogjs/platform';
import angular from '@analogjs/vite-plugin-angular';
import nitro from '@analogjs/vite-plugin-nitro';

import { PRERENDER_ROUTES, SITE_URL } from './src/app/routes.ts';

/**
 * `npm start` against a local API (`docker compose up -d db api`, or `./mvnw spring-boot:run` with
 * EACTES_API_PROXY=http://127.0.0.1:8080): same /api path as production, where the edge Caddy routes
 * www.alex-app.fr/api/* to the API container.
 *
 * A plain `server.proxy` is not enough: the nitro plugin's dev middleware intercepts /api/* (server
 * functions) before Vite installs its proxy. This middleware is registered first — its plugin sits
 * before nitro() below — and forwards /api/* to the local API, cookies and headers included.
 */
function apiDevProxy(): Plugin {
  return {
    name: 'eactes-api-dev-proxy',
    apply: 'serve',
    configureServer(server) {
      const target = new URL(process.env['EACTES_API_PROXY'] ?? 'http://127.0.0.1:8095');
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
          res.end('Local API unreachable — is it running? (EACTES_API_PROXY)');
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
    analog({ content: { highlighter: 'prism' } }),
    angular(),
    // SSR + static pre-rendering are Nitro's job. Without this plugin (Analog 3 on Vite 8) `vite build`
    // only produces the client; the Dockerfile expects dist/analog/public (one page per folder).
    // `routes` must be a resolved array: Nitro's config is serialized, a function would not survive.
    nitro({
      ssr: true,
      static: true,
      prerender: {
        routes: PRERENDER_ROUTES,
        sitemap: { host: SITE_URL },
      },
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
