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
