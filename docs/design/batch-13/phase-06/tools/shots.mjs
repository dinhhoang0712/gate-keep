// Render prototypes at 1280 and 360. Run from frontend/:  node ../docs/design/batch-13/phase-06/tools/shots.mjs [page ...] [--tag=r1]
import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
const require = createRequire(path.resolve(process.cwd(), 'package.json'));
const { chromium } = require('@playwright/test');
const here = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(here, '../prototypes');
const args = process.argv.slice(2);
const tag = (args.find((a) => a.startsWith('--tag=')) || '--tag=').slice(6);
let pages = args.filter((a) => !a.startsWith('--'));
if (!pages.length) pages = ['home', 'event', 'checkout', 'tickets', 'organizer', 'audit', 'gate#admit', 'gate#provisional', 'gate#deny', 'gate#duplicate', 'gate#all', 'login'];
const browser = await chromium.launch({ channel: process.platform === 'win32' ? 'msedge' : undefined });
for (const w of [1280, 360]) {
  const ctx = await browser.newContext({ viewport: { width: w, height: w === 360 ? 740 : 900 }, deviceScaleFactor: 1 });
  const pg = await ctx.newPage();
  for (const p of pages) {
    const [name, hash] = p.split('#');
    await pg.goto(pathToFileURL(path.join(root, name + '.html')).href + (hash ? '#' + hash : ''));
    await pg.evaluate(() => document.fonts.ready);
    await pg.waitForTimeout(250);
    const over = await pg.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    const file = path.join(root, 'shots', `${name}${hash ? '-' + hash : ''}${tag ? '-' + tag : ''}-${w}.png`);
    await pg.screenshot({ path: file, fullPage: true });
    console.log(w, p, over > 1 ? 'H-OVERFLOW ' + over + 'px' : 'ok');
  }
  await ctx.close();
}
await browser.close();
