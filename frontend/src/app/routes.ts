/**
 * Site routes, in a module without Angular: vite.config.ts imports it for the pre-render list and the
 * sitemap. Add every new page here, otherwise it is not pre-rendered (the static server answers 404).
 */

export const SITE_URL = 'https://www.e-actes.app';

export const PRERENDER_ROUTES: string[] = ['/', '/404'];
