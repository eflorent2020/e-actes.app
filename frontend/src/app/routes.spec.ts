import { describe, expect, it } from 'vitest';

import { EMAIL_LINK_PATHS, PRERENDER_ROUTES } from './routes';

describe('liens des emails (IMPLEMENTATION-socle.md, phase 3)', () => {
  it.each(EMAIL_LINK_PATHS)('%s est pré-rendu', (path) => {
    expect(PRERENDER_ROUTES).toContain(path);
  });
});
