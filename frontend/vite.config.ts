/// <reference types="vitest" />

import { defineConfig } from 'vite';
import analog from '@analogjs/platform';
import angular from '@analogjs/vite-plugin-angular';
import nitro from '@analogjs/vite-plugin-nitro';

import { PRERENDER_ROUTES, SITE_URL } from './src/app/routes.ts';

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
    // `npm start` against a local API (`docker compose up -d db api`): same /api path as production,
    // where the edge Caddy routes www.e-actes.app/api/* to the API container.
    proxy: {
      '/api': process.env['EACTES_API_PROXY'] ?? 'http://127.0.0.1:8095',
    },
  },
  plugins: [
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
