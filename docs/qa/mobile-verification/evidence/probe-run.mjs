import { createRequire } from 'node:module';
const require = createRequire('D:/Dev/project/reliable-event-ticketing/frontend/');
const pw = require('@playwright/test'); const [engine, spki, out] = process.argv.slice(2);
const base = 'C:/Users/Admin/AppData/Local/ms-playwright/';
const cfg = { chromium: { type: pw.chromium, opts: { executablePath: base + 'chromium-1243/chrome-win64/chrome.exe', args: ['--host-resolver-rules=MAP 192.168.0.105 127.0.0.1', `--ignore-certificate-errors-spki-list=${spki}`, '--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream'] } },
  firefox: { type: pw.firefox, opts: { executablePath: base + 'firefox-1555/firefox/firefox.exe', firefoxUserPrefs: { 'media.navigator.streams.fake': true, 'media.navigator.permission.disabled': true, 'network.dns.localDomains': '192.168.0.105' } } },
  webkit: { type: pw.webkit, opts: { executablePath: base + 'webkit-2370/Playwright.exe' } } }[engine];
const browser = await cfg.type.launch(cfg.opts);
const ctx = await browser.newContext({ ignoreHTTPSErrors: engine !== 'chromium', permissions: engine === 'chromium' ? ['camera'] : [] });
const page = await ctx.newPage();
await page.goto('https://' + (engine === 'chromium' ? '192.168.0.105' : '127.0.0.1') + ':8443/mv-probe/', { waitUntil: 'load' });
await page.waitForTimeout(2500); await page.click('#cam'); await page.waitForTimeout(1500); await page.click('#mark'); await page.click('#swreg'); await page.waitForTimeout(1500);
const o = JSON.parse(await page.inputValue('#out')); const summary = Object.fromEntries(Object.entries(o.checks).map(([k, v]) => [k, v.state + (v.detail ? ' | ' + v.detail : '')]));
console.log(JSON.stringify({ engine, ua: o.ua, summary }, null, 1));
await browser.close();
