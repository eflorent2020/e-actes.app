import { describe, expect, it } from 'vitest';

import { authorizationRequestOf, defaultDeviceName, resourceLabel, systemOf } from './authorize';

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

  it('refuse un lien incomplet (paramètre OAuth manquant)', () => {
    const without = (name: string) => {
      const q = new URLSearchParams(DESKTOP_URL);
      q.delete(name);
      return q;
    };
    expect(authorizationRequestOf(without('state'))).toBeNull();
    expect(authorizationRequestOf(without('code_challenge'))).toBeNull();
    expect(authorizationRequestOf(new URLSearchParams())).toBeNull();
  });

  it('accepte la demande d’un assistant MCP (Claude Code) : sans dpop_jkt ni resource, rappel sur localhost', () => {
    const claude = new URLSearchParams(
      'response_type=code&client_id=eactes-assistant&redirect_uri=http%3A%2F%2Flocalhost%3A41234%2Fcallback' +
        '&code_challenge=Qb0AnX9N8ugm69iXgxBdf1zM5HRzgDhNQEYESKzwS_M&code_challenge_method=S256' +
        '&state=bhauQaV5nfcXji021wIhP910EZ-TK26GhYpuXNM8-1o&scope=mcp%3Atools',
    );
    const request = authorizationRequestOf(claude);
    expect(request).toEqual({
      response_type: 'code',
      client_id: 'eactes-assistant',
      redirect_uri: 'http://localhost:41234/callback',
      code_challenge: 'Qb0AnX9N8ugm69iXgxBdf1zM5HRzgDhNQEYESKzwS_M',
      code_challenge_method: 'S256',
      state: 'bhauQaV5nfcXji021wIhP910EZ-TK26GhYpuXNM8-1o',
      scope: 'mcp:tools',
    });
  });
});

describe('resourceLabel', () => {
  it('nomme les services connus, rend l’URI sinon', () => {
    expect(resourceLabel('https://ocr.e-actes.app').title).toContain('OCR');
    expect(resourceLabel('https://api.e-actes.app/backup').title).toContain('Sauvegarde');
    expect(resourceLabel('https://inconnu.example')).toEqual({
      title: 'https://inconnu.example',
      detail: '',
    });
  });
});

describe('defaultDeviceName', () => {
  const WINDOWS =
    'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36';
  const params = (s: string) => new URLSearchParams(s);

  it('reprend le nom proposé par l’app (« coffre — poste »)', () => {
    expect(
      defaultDeviceName(params('device_hint=Cabinet%20Dupont%20%E2%80%94%20PC-ACCUEIL'), WINDOWS),
    ).toBe('Cabinet Dupont — PC-ACCUEIL');
  });

  it('nettoie (caractères de contrôle, espaces) et tronque à 64', () => {
    expect(defaultDeviceName(params('device_hint=%20A%0A%09B%20%20C%20'), WINDOWS)).toBe('A B C');
    expect(defaultDeviceName(params(`device_hint=${'x'.repeat(80)}`), WINDOWS)).toHaveLength(64);
  });

  it('sans nom proposé : « Obsidian — <système> », ou « Obsidian »', () => {
    expect(defaultDeviceName(params(''), WINDOWS)).toBe('Obsidian — Windows');
    expect(defaultDeviceName(params('device_hint=%20'), 'Mozilla/5.0 (X11; Linux x86_64)')).toBe(
      'Obsidian — Linux',
    );
    expect(defaultDeviceName(params(''), 'curl/8')).toBe('Obsidian');
    expect(defaultDeviceName(params('client_id=eactes-assistant'), WINDOWS)).toBe(
      'Assistant IA — Windows',
    );
  });
});

describe('systemOf', () => {
  it('reconnaît les systèmes courants', () => {
    expect(systemOf('Mozilla/5.0 (Macintosh; Intel Mac OS X 14_5)')).toBe('macOS');
    expect(systemOf('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X)')).toBe('iOS');
    expect(systemOf('Mozilla/5.0 (Linux; Android 14)')).toBe('Android');
    expect(systemOf('Mozilla/5.0 (X11; CrOS x86_64 15000)')).toBe('ChromeOS');
  });
});
