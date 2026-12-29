// Run from frontend/: node ../docs/design/batch-13/phase-06/motion/tools/verify.cjs
const path = require('path');
const { chromium } = require(path.resolve(process.cwd(), 'node_modules/playwright'));
const root = path.resolve(__dirname, '..'); const shots = path.join(root, 'shots');
const url = f => 'file:///' + path.join(root, 'prototypes', f).replace(/\\/g, '/');
(async () => {
  const b = await chromium.launch({ channel: 'msedge' });
  const errs = [];
  for (const reduce of ['no-preference', 'reduce']) {
    const ctx = await b.newContext({ viewport: { width: 760, height: 900 }, reducedMotion: reduce });
    const p = await ctx.newPage();
    p.on('pageerror', e => errs.push(reduce + ' ' + e.message)); p.on('console', m => m.type() === 'error' && errs.push(m.text()));
    const tag = reduce === 'reduce' ? '-rm' : '';
    // countdown
    await p.goto(url('countdown.html'));
    await p.click('#run');
    for (const s of [300, 120, 30, 3]) { await p.click(`[data-jump="${s}"]`); await p.waitForTimeout(450); await p.screenshot({ path: `${shots}/countdown-${s}${tag}.png`, clip: { x: 0, y: 40, width: 760, height: 260 } }); }
    await p.evaluate(() => { document.querySelector('#run').click(); });
    await p.click('#x10'); await p.waitForTimeout(500);
    await p.evaluate(()=>{const b=document.querySelector('[data-jump="3"]');b.dataset.jump='1';b.click()}); await p.waitForTimeout(2500);
    const stage = await p.getAttribute('#cd', 'data-stage'); const logTxt = await p.textContent('#log');
    console.log(reduce, 'countdown end stage', stage, 'log', logTxt);
    await p.screenshot({ path: `${shots}/countdown-expired${tag}.png`, clip: { x: 0, y: 40, width: 760, height: 260 } });
    // overlays
    await p.goto(url('overlays.html'));
    await p.click('#ok'); await p.click('#er'); await p.click('#om'); await p.waitForTimeout(400);
    await p.screenshot({ path: `${shots}/overlays-modal${tag}.png` });
    await p.keyboard.press('Escape'); await p.waitForTimeout(400);
    console.log(reduce, 'focus returned to', await p.evaluate(() => document.activeElement.id));
    await p.click('#od'); await p.waitForTimeout(500); await p.screenshot({ path: `${shots}/overlays-drawer${tag}.png` });
    // skeleton
    await p.goto(url('skeleton.html')); await p.waitForTimeout(700); await p.screenshot({ path: `${shots}/skeleton-loading${tag}.png` });
    await p.waitForTimeout(1500); await p.screenshot({ path: `${shots}/skeleton-loaded${tag}.png` });
    // checkin
    await p.goto(url('checkin-results.html'));
    for (const k of ['admit', 'prov', 'deny', 'dup']) { await p.click(`button[data-o="${k}"]`); await p.waitForTimeout(1000); await p.screenshot({ path: `${shots}/checkin-${k}${tag}.png`, clip: { x: 0, y: 260, width: 760, height: 330 } }); console.log(reduce, k, await p.getAttribute('#res', 'data-o'), await p.getAttribute('#res', 'data-authoritative')); }
    // offline
    await p.goto(url('offline-banner.html'));
    await p.click('#off'); await p.waitForTimeout(1900); await p.screenshot({ path: `${shots}/offline-off${tag}.png` });
    await p.click('#on'); await p.waitForTimeout(2300); await p.screenshot({ path: `${shots}/offline-synced${tag}.png` });
    await p.waitForTimeout(4500); console.log(reduce, 'banner hidden', !(await p.evaluate(() => document.getElementById('bw').classList.contains('show'))));
    // count-up
    await p.goto(url('count-up.html')); await p.waitForTimeout(150);
    const mid = await p.textContent('#v0'); await p.waitForTimeout(1000);
    console.log(reduce, 'countup mid', mid, 'final', await p.textContent('#v0'));
    await p.screenshot({ path: `${shots}/countup${tag}.png` });
    await ctx.close();
  }
  await b.close(); console.log('errors:', errs);
})();
