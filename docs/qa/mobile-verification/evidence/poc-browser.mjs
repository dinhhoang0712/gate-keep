import { createRequire } from 'node:module';
const require = createRequire('D:/Dev/project/reliable-event-ticketing/frontend/');
const { chromium } = require('@playwright/test');
const spki = process.argv[2], url = 'https://192.168.0.105:8443/checkin';
const browser = await chromium.launch({ executablePath: 'C:/Users/Admin/AppData/Local/ms-playwright/chromium-1243/chrome-win64/chrome.exe', headless: true, args: [
  '--host-resolver-rules=MAP 192.168.0.105 127.0.0.1', `--ignore-certificate-errors-spki-list=${spki}`,
  '--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream'] });
const ctx = await browser.newContext({ permissions: ['camera'], viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });
const page = await ctx.newPage();
const reqs = [], errs = [];
page.on('request', r => reqs.push(r.url())); page.on('console', m => m.type() === 'error' && errs.push(m.text().slice(0, 160)));
await page.goto(url, { waitUntil: 'networkidle' });
const r = await page.evaluate(async () => {
  const reg = await navigator.serviceWorker.ready;
  const idb = await new Promise((res) => { const q = indexedDB.open('poc-probe'); q.onsuccess = () => { q.result.close(); indexedDB.deleteDatabase('poc-probe'); res(true); }; q.onerror = () => res(false); });
  const s = await fetch('/api/checkin/device/session', { headers: { Authorization: 'Bearer invalid' } });
  const blocked = await fetch('/api/user').then(x => x.status);
  let cam = 'n/a'; try { const m = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: 'environment' } } }); cam = 'stream ' + m.getVideoTracks().length; m.getTracks().forEach(t => t.stop()); } catch (e) { cam = e.name; }
  return { isSecureContext, origin: location.origin, swScope: reg.scope, swState: reg.active?.state, controller: !!navigator.serviceWorker.controller, idb, sessionStatus: s.status, blockedApiStatus: blocked, cam, manifest: !!document.querySelector('link[rel=manifest]') };
});
await ctx.setOffline(true); await page.reload({ waitUntil: 'domcontentloaded' });
const offlineShell = await page.evaluate(() => document.body.innerText.length > 50 && !!document.querySelector('#root *'));
await ctx.setOffline(false);
const bad = reqs.filter(u => !u.startsWith('https://192.168.0.105:8443/') && !u.startsWith('data:') && !u.startsWith('blob:'));
console.log(JSON.stringify({ ...r, offOriginRequests: bad, offlineReloadShell: offlineShell, localhostRefs: reqs.filter(u => /localhost|127\.0\.0\.1/.test(u)).length, requests: reqs.length, consoleErrors: errs }, null, 1));
await browser.close();
