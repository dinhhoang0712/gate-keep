// Builds the REAL production bundle into tmp/poc-b08-dist/v1 and derives v2 by renaming the main asset (update emulation).
import { build } from 'vite';
import fs from 'node:fs';
import path from 'node:path';
const root = path.resolve('tmp/poc-b08-dist'); fs.rmSync(root, { recursive: true, force: true });
await build({ configFile: path.resolve('vite.config.js'), logLevel: 'silent', build: { outDir: path.join(root, 'v1'), emptyOutDir: true } });
fs.cpSync(path.join(root, 'v1'), path.join(root, 'v2'), { recursive: true });
const v2 = path.join(root, 'v2'); const main = fs.readdirSync(path.join(v2, 'assets')).find((f) => /^index-.*\.js$/.test(f));
fs.renameSync(path.join(v2, 'assets', main), path.join(v2, 'assets', 'index-V2POC.js'));
for (const f of ['index.html', 'checkin-sw.js']) {
  const p = path.join(v2, f); let s = fs.readFileSync(p, 'utf8').split(`/assets/${main}`).join('/assets/index-V2POC.js');
  if (f === 'checkin-sw.js') s = s.replace(/gate-keep-gate-\d+/, 'gate-keep-gate-2222222222');
  fs.writeFileSync(p, s);
}
console.log('dist ready');
