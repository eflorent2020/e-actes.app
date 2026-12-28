// Acceptance tests against production (README.md): run after a release, never on a branch. The accounts they
// create are removed before and after the run, failed or not (support/accounts.js#cleanup).
import { cleanup } from './support/accounts.js';

export const config = {
  name: 'alex-app-acceptance',
  tests: './tests/*_test.js',
  output: './output',
  helpers: {
    Playwright: {
      url: process.env.ACCEPTANCE_BASE_URL ?? 'https://www.alex-app.fr',
      browser: 'chromium',
      show: process.env.ACCEPTANCE_SHOW === '1',
      locale: 'fr-FR',
      waitForTimeout: 30_000,
      // the pages are pre-rendered: wait until the application has taken over before clicking
      waitForNavigation: 'networkidle',
    },
  },
  // leftovers of an earlier run first, then whatever this run left, even when it failed
  bootstrap: cleanup,
  teardown: cleanup,
};
