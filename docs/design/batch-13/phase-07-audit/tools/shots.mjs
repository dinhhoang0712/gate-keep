// Usage (from frontend/): node ../docs/design/batch-13/phase-07-audit/tools/shots.mjs <tag> [filter]
import { createRequire } from 'node:module';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
const require = createRequire(path.resolve(process.cwd(), 'package.json'));
const { chromium } = require('playwright');
const root = path.resolve(import.meta.dirname, '..', 'prototypes');
const tag = process.argv[2] || 'r1', only = process.argv[3];
const S = [['overview', 'overview.html', 1], ['overview-24h', 'overview.html?range=24h', 1], ['log', 'log.html', 1], ['log-detail', 'log.html?sheet=dup', 0], ['log-attention', 'log.html?preset=attention&dense=1', 1], ['log-empty', 'log.html?preset=failed&range=today&action=LOGIN', 1],
  ['trace', 'trace.html', 1], ['trace-ticket', 'trace.html?mode=ticket', 1], ['recon', 'recon.html', 1], ['recon-failures', 'recon.html?tab=failures', 1], ['recon-runs', 'recon.html?tab=runs', 1], ['recon-review', 'recon.html?dialog=review', 0],
  ['export', 'export.html', 1], ['export-confirm', 'export.html?state=confirm', 0], ['export-progress', 'export.html?state=progress', 0], ['export-done', 'export.html?state=done', 0], ['export-error', 'export.html?state=error', 0],
  ['replay-confirm', 'export.html?panel=replay&state=confirm', 0], ['replay-progress', 'export.html?panel=replay&state=progress', 0], ['replay-done', 'export.html?panel=replay&state=done', 0]];
const b = await chromium.launch({ channel: 'msedge' });
for (const [w, h] of [[1280, 900], [360, 780]]) {
  const ctx = await b.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1, locale: 'vi-VN', timezoneId: 'Asia/Ho_Chi_Minh' });
  for (const [name, url, full] of S) {
    if (only && !name.startsWith(only)) continue;
    const p = await ctx.newPage(); const errs = [];
    p.on('pageerror', (e) => errs.push(e.message)); p.on('console', (m) => m.type() === 'error' && errs.push(m.text()));
    await p.goto(pathToFileURL(path.join(root, url.split('?')[0])).href + (url.includes('?') ? '?' + url.split('?')[1] : ''));
    await p.evaluate(() => document.fonts.ready); await p.waitForTimeout(150);
    const ovf = await p.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    await p.screenshot({ path: path.join(root, 'shots', `${name}-${tag}-${w}.png`), fullPage: !!full });
    console.log(name, w, 'overflowX=' + ovf, errs.length ? 'ERR ' + errs.slice(0, 2).join(' | ') : '');
    await p.close();
  }
  await ctx.close();
}
await b.close();
