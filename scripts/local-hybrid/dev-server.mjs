// Local Hybrid - Vite dev server on a dedicated port with a same-origin proxy to the LOCAL backend (mirrors frontend/nginx.conf routing).
// Uses the frontend's own vite.config.js (plugins, PWA) and only adds server options; no frontend file is edited.
//   /api/user, /api/user/*  -> identity-service      everything else under /api -> ticketing-platform
// Started by start.ps1 (environment: LH_WEB_PORT, LH_IDENTITY_TARGET, LH_TICKETING_TARGET, LH_FRONTEND_DIR). Refuses ports below 58000.
import { pathToFileURL } from 'node:url';
import path from 'node:path';

const fe = process.env.LH_FRONTEND_DIR;
const port = Number(process.env.LH_WEB_PORT);
const identity = process.env.LH_IDENTITY_TARGET;
const ticketing = process.env.LH_TICKETING_TARGET;
if (!fe || !identity || !ticketing || !(port >= 58000)) throw new Error('LH_FRONTEND_DIR, LH_IDENTITY_TARGET, LH_TICKETING_TARGET and LH_WEB_PORT (>= 58000) are required');
for (const t of [identity, ticketing]) if (!/^http:\/\/(127\.0\.0\.1|localhost):58\d{3}$/.test(t)) throw new Error(`refusing proxy target ${t}: only local-hybrid ports (58xxx) are allowed`);

const { createServer } = await import(pathToFileURL(path.join(fe, 'node_modules', 'vite', 'dist', 'node', 'index.js')).href);
const opts = { target: undefined, changeOrigin: true };
const server = await createServer({
  root: fe,
  configFile: path.join(fe, 'vite.config.js'),
  server: {
    host: '127.0.0.1', port, strictPort: true,
    proxy: {
      '^/api/user(/|$)': { ...opts, target: identity },
      '^/api(/|$)': { ...opts, target: ticketing },
    },
  },
});
await server.listen();
server.printUrls();
