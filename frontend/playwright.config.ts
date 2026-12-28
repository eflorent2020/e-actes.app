import { defineConfig } from '@playwright/test';

/**
 * Parcours de bout en bout contre la pile locale (IMPLEMENTATION-socle.md, phase 8) : `docker compose up -d`
 * (api avec ALEX_MAIL_MODE=log, ALEX_PAYMENT_PROVIDER=fake) et le site sur E2E_BASE_URL (par défaut le serveur de
 * développement, `npm start`). Fichiers `e2e/*.e2e.ts`, distincts des tests unitaires Vitest (`*.spec.ts`).
 */
export default defineConfig({
  testDir: 'e2e',
  testMatch: '**/*.e2e.ts',
  timeout: 120_000,
  expect: { timeout: 15_000 },
  fullyParallel: false,
  workers: 1,
  reporter: process.env['CI'] ? 'github' : 'list',
  use: {
    baseURL: process.env['E2E_BASE_URL'] ?? 'http://localhost:4200',
    locale: 'fr-FR',
    timezoneId: 'Europe/Paris',
    trace: 'retain-on-failure',
    // En local, le Chrome installé ; en CI, le Chromium de Playwright (npx playwright install chromium).
    channel: process.env['CI'] ? undefined : 'chrome',
  },
});
