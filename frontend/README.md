# frontend: alex-web

Angular 22 + AnalogJS 3. File routes in `src/app/pages/` (`index.page.ts` → `/`, `[...page-not-found].page.ts`
→ 404). Every route is pre-rendered at build time (`npm run build` → `dist/analog/public`) and served as static
files by Caddy (`Caddyfile`, `Dockerfile`): **add each new route to `src/app/routes.ts`**, otherwise it answers 404.

```bash
npm install
npm start          # http://localhost:4200, /api proxied to the local API (vite.config.ts)
npm run build
npx vitest run     # tests only where AGENT.md requires them
npm run budget     # after a build: initial JS ≤ 150 kB gzip, no uPlot outside /admin (also in CI)
npm run e2e        # Playwright journeys + axe, against the local stack (below)
```

**End-to-end** (`e2e/*.e2e.ts`, `playwright.config.ts`): the local stack must run — `docker compose up -d`
(API in `ALEX_MAIL_MODE=log`: the journeys read the emailed links in its log, and set roles with `psql` in the
`db` container) — and the site on `E2E_BASE_URL` (default `http://localhost:4200`, `npm start`). Locally the
installed Chrome is used. The client journeys seed the demo catalogue, trial plan and fictitious seller
(`../scripts/dev-seed-catalog.sql`, local stack only — also handy to work on the account pages by hand:
`docker exec -i alex-db-1 psql -U alex -d alex < scripts/dev-seed-catalog.sql`). Each run creates a few accounts: the API allows 10 emails per hour and per IP, so restart
the `api` container to run it more often.

The API is same-origin: call `/api/...` with `HttpClient`.

## Layout

- `src/app/routes.ts`: every route (pre-render list, sitemap, navigation).
- `src/app/auth/`: the API contract types, the session service (same-origin `/api`, CSRF cookie) and
  the client-side validators; `src/app/pages/compte/`: the account pages (login, register, lost
  password, and the two emailed-link pages). Flow and endpoints: [DESIGN.md](../DESIGN.md).
- `src/app/content/site.ts`: brand, links, legal identity, navigation. Claims about the plugin must match its
  README (https://github.com/eflorent2020/e-actes-obsidian-plugin).
- `src/app/api/`: the only door to the API (`http.ts`: CSRF, `ApiError`, 30 s timeout), one service per domain,
  the generated contract types (`types/`, `npm run api:types`), the second-factor and step-up interceptors.
- `src/app/state/`: shared signals (session's second factor, admin session, step-up).
- `src/app/ui/`: header, footer, page hero, icons (`ea-icon`), the vault and anonymisation mock-ups; the signed-in
  shells (`app-shell`, `admin-shell`), screen states, dialogs, `data/` (formats, table, filters, badges) and
  `charts/` (SVG charts, uPlot time series loaded lazily in /admin only).
- `src/content/ressources/*.md`: the Ressources guides (frontmatter `title`, `description`, `slug`, `categorie`,
  `date`, `lecture`, `ordre`). Add each slug to `RESSOURCES` in `src/app/routes.ts`, otherwise it is not pre-rendered.
- `src/styles/`: `base`, `layout`, `components` come from mcp.alex-app.fr (same brand); `brand.css` holds what
  this site adds (serif accent, mock-ups, workflow, network boundary).
