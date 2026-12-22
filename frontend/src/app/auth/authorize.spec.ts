import { describe, expect, it } from 'vitest';

import { authorizationRequestOf, resourceLabel } from './authorize';

const DESKTOP_URL =
  'response_type=code&client_id=eactes-desktop&redirect_uri=http%3A%2F%2F127.0.0.1%3A43595%2Fcallback' +
  '&code_challenge=Qb0AnX9N8ugm69iXgxBdf1zM5HRzgDhNQEYESKzwS_M&code_challenge_method=S256' +
  '&state=bhauQaV5nfcXji021wIhP910EZ-TK26GhYpuXNM8-1o&dpop_jkt=uivHIiFt0kO1M9MPjvGxOHixtdF8_GpxeEoH_15-fuI' +
  '&resource=https%3A%2F%2Focr.e-actes.app&resource=https%3A%2F%2Fmcp.e-actes.app';

describe('authorizationRequestOf', () => {
  it('lit la demande de l’app de bureau, ressources répétées comprises', () => {
    expect(authorizationRequestOf(new URLSearchParams(DESKTOP_URL))).toEqual({
      response_type: 'code',
      client_id: 'eactes-desktop',
      redirect_uri: 'http://127.0.0.1:43595/callback',
      code_challenge: 'Qb0AnX9N8ugm69iXgxBdf1zM5HRzgDhNQEYESKzwS_M',
      code_challenge_method: 'S256',
      state: 'bhauQaV5nfcXji021wIhP910EZ-TK26GhYpuXNM8-1o',
      dpop_jkt: 'uivHIiFt0kO1M9MPjvGxOHixtdF8_GpxeEoH_15-fuI',
      resource: ['https://ocr.e-actes.app', 'https://mcp.e-actes.app'],
    });
  });

  it('garde scope s’il est donné', () => {
    expect(
      authorizationRequestOf(new URLSearchParams(`${DESKTOP_URL}&scope=ocr%3Aconvert`))?.scope,
    ).toBe('ocr:convert');
  });

  it('refuse un lien incomplet (paramètre ou ressource manquant)', () => {
    const without = (name: string) => {
      const q = new URLSearchParams(DESKTOP_URL);
      q.delete(name);
      return q;
    };
    expect(authorizationRequestOf(without('state'))).toBeNull();
    expect(authorizationRequestOf(without('dpop_jkt'))).toBeNull();
    expect(authorizationRequestOf(without('resource'))).toBeNull();
    expect(authorizationRequestOf(new URLSearchParams())).toBeNull();
  });
});

describe('resourceLabel', () => {
  it('nomme les services connus, rend l’URI sinon', () => {
    expect(resourceLabel('https://ocr.e-actes.app').title).toContain('OCR');
    expect(resourceLabel('https://inconnu.example')).toEqual({
      title: 'https://inconnu.example',
      detail: '',
    });
  });
});
