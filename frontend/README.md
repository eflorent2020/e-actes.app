# frontend: eactes-web

Angular 22 + AnalogJS 3. File routes in `src/app/pages/` (`index.page.ts` → `/`, `[...page-not-found].page.ts`
→ 404). Every route is pre-rendered at build time (`npm run build` → `dist/analog/public`) and served as static
files by Caddy (`Caddyfile`, `Dockerfile`): **add each new route to `src/app/routes.ts`**, otherwise it answers 404.

```bash
npm install
npm start          # http://localhost:4200, /api proxied to the local API (vite.config.ts)
npm run build
npx vitest run     # tests only where AGENT.md requires them
```

The API is same-origin: call `/api/...` with `HttpClient`.

## Layout

- `src/app/routes.ts`: every route (pre-render list, sitemap, navigation).
- `src/app/auth/`: the API contract types, the session service (same-origin `/api`, CSRF cookie) and
  the client-side validators; `src/app/pages/compte/`: the account pages (login, register, lost
  password, and the two emailed-link pages). Flow and endpoints: [DESIGN.md](../DESIGN.md).
- `src/app/content/site.ts`: brand, links, legal identity, navigation. Claims about the plugin must match its
  README (https://github.com/eflorent2020/e-actes-obsidian-plugin).
- `src/app/ui/`: header, footer, page hero, icons (`ea-icon`), the vault and anonymisation mock-ups.
- `src/content/ressources/*.md`: the Ressources guides (frontmatter `title`, `description`, `slug`, `categorie`,
  `date`, `lecture`, `ordre`). Add each slug to `RESSOURCES` in `src/app/routes.ts`, otherwise it is not pre-rendered.
- `src/styles/`: `base`, `layout`, `components` come from mcp.alex-app.fr (same brand); `brand.css` holds what
  this site adds (serif accent, mock-ups, workflow, network boundary).
