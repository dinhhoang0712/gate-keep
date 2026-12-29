'use strict';
// Feature-detection probe. Every capability is tested in try/catch; nothing here is used by the application.
const rows = [], $ = (id) => document.getElementById(id), logEl = $('log'), t0 = Date.now();
const results = { at: new Date().toISOString(), ua: navigator.userAgent, checks: {}, lifecycle: [] };
function log(msg) { const s = `+${((Date.now() - t0) / 1000).toFixed(1)}s ${msg}`; results.lifecycle.push(s); const d = document.createElement('div'); d.textContent = s; logEl.prepend(d); render(); }
function put(name, state, detail = '') { results.checks[name] = { state, detail: String(detail).slice(0, 200) }; render(); }
function render() {
  const tb = document.querySelector('#t tbody'); tb.textContent = '';
  for (const [k, v] of Object.entries(results.checks)) { const tr = document.createElement('tr'); for (const [i, x] of [k, v.state, v.detail].entries()) { const td = document.createElement('td'); td.textContent = x; if (i === 1) td.className = x === 'OK' ? 'ok' : x === 'MISSING' || x === 'FAIL' ? 'no' : 'na'; tr.appendChild(td); } tb.appendChild(tr); }
  $('out').value = JSON.stringify(results, null, 1);
}
const has = (cond) => (cond ? 'OK' : 'MISSING');
async function auto() {
  put('isSecureContext', has(window.isSecureContext), location.origin);
  put('display-mode', 'INFO', ['standalone', 'browser', 'minimal-ui', 'fullscreen'].find((m) => matchMedia(`(display-mode: ${m})`).matches) + (navigator.standalone ? ' (iOS standalone)' : ''));
  put('serviceWorker API', has('serviceWorker' in navigator));
  put('indexedDB', has('indexedDB' in window));
  try { const ok = await new Promise((res, rej) => { const q = indexedDB.open('mv-probe-tmp'); q.onsuccess = () => { q.result.close(); indexedDB.deleteDatabase('mv-probe-tmp'); res(true); }; q.onerror = () => rej(q.error); }); put('IndexedDB open/delete', has(ok)); } catch (e) { put('IndexedDB open/delete', 'FAIL', e.name); }
  put('crypto.subtle (SHA-256)', 'pending'); try { const d = await crypto.subtle.digest('SHA-256', new TextEncoder().encode('x')); put('crypto.subtle (SHA-256)', has(d.byteLength === 32)); } catch (e) { put('crypto.subtle (SHA-256)', 'FAIL', e.name); }
  try { put('crypto.subtle RSASSA verify import', 'pending'); await crypto.subtle.generateKey({ name: 'RSASSA-PKCS1-v1_5', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' }, false, ['sign', 'verify']); put('crypto.subtle RSASSA verify import', 'OK', 'RS256 keys supported'); } catch (e) { put('crypto.subtle RSASSA verify import', 'FAIL', e.name); }
  put('crypto.randomUUID', has(typeof crypto.randomUUID === 'function'));
  put('navigator.locks (Web Locks)', has(!!navigator.locks?.request), 'app falls back to DEGRADED if missing');
  put('AbortSignal.timeout', has(typeof AbortSignal !== 'undefined' && typeof AbortSignal.timeout === 'function'), 'used unguarded by the app');
  put('createImageBitmap', has(typeof createImageBitmap === 'function'));
  put('mediaDevices.getUserMedia', has(!!navigator.mediaDevices?.getUserMedia));
  put('Wake Lock API', has('wakeLock' in navigator), 'not used by the app');
  put('BarcodeDetector', has('BarcodeDetector' in window), 'not used (app uses jsQR)');
  put('Vibration API', has('vibrate' in navigator), 'haptics are optional');
  put('Notification / Push', has('Notification' in window), 'not used');
  put('navigator.onLine', 'INFO', String(navigator.onLine));
  if (navigator.storage) {
    try { put('storage.persisted() before', 'INFO', String(await navigator.storage.persisted?.())); } catch (e) { put('storage.persisted() before', 'FAIL', e.name); }
    try { const g = await Promise.race([navigator.storage.persist?.(), new Promise((r) => setTimeout(() => r('timeout'), 4000))]); put('storage.persist() request', g === true ? 'OK' : 'NA', g === true ? 'granted' : g === 'timeout' ? 'no answer in 4 s (permission prompt pending?)' : 'not granted (browser may decide silently)'); } catch (e) { put('storage.persist() request', 'FAIL', e.name); }
    try { const e = await navigator.storage.estimate(); put('storage.estimate', 'INFO', `${Math.round((e.usage || 0) / 1024)} KB used / ${Math.round((e.quota || 0) / 1048576)} MB quota`); } catch (e) { put('storage.estimate', 'FAIL', e.name); }
  } else put('navigator.storage', 'MISSING');
  for (const [name, path, want] of [['same-origin API reachable (expect 401)', '/api/checkin/device/session', 401], ['admin API blocked (expect 404)', '/api/user', 404], ['JWKS (expect 200)', '/.well-known/jwks.json', 200], ['app manifest (expect 200)', '/checkin.webmanifest', 200]]) {
    try { const r = await fetch(path, { headers: { 'X-Device-Key': 'probe-invalid' }, cache: 'no-store' }); put(name, r.status === want ? 'OK' : 'FAIL', `HTTP ${r.status}`); } catch (e) { put(name, 'FAIL', e.name + ' (mixed content / TLS / offline?)'); }
  }
  const reg = 'serviceWorker' in navigator ? await navigator.serviceWorker.getRegistrations().catch(() => []) : [];
  put('existing SW registrations on this origin', 'INFO', reg.map((r) => r.scope + ' ' + (r.active?.state || '')).join('; ') || 'none');
  log('automatic checks complete');
}
let stream;
async function cam() {
  try {
    stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 } }, audio: false });
    const tr = stream.getVideoTracks()[0], s = tr.getSettings?.() || {}, c = tr.getCapabilities?.() || {};
    $('v').srcObject = stream; await $('v').play();
    put('camera rear (facingMode environment)', 'OK', `facing=${s.facingMode || '?'} ${s.width}x${s.height} label=${tr.label ? 'present' : 'hidden'}`);
    put('camera torch capability', c.torch ? 'OK' : 'NA', c.torch ? 'torch supported' : 'torch not supported (UI shows a message)');
    tr.addEventListener('ended', () => log('camera track ENDED (browser stopped it)')); tr.addEventListener('mute', () => log('camera track MUTED')); tr.addEventListener('unmute', () => log('camera track UNMUTED'));
    try { put('enumerateDevices videoinput', 'INFO', (await navigator.mediaDevices.enumerateDevices()).filter((d) => d.kind === 'videoinput').length + ' camera(s)'); } catch (e) { put('enumerateDevices videoinput', 'FAIL', e.name); }
    log('camera started — now background the app / lock the screen for ~30 s, then return');
  } catch (e) { put('camera rear (facingMode environment)', 'FAIL', `${e.name}: ${e.message}`); }
}
function stop() { stream?.getTracks().forEach((t) => t.stop()); stream = null; $('v').srcObject = null; log('camera stopped by user'); }
function trackState() { const tr = stream?.getVideoTracks()[0]; return tr ? `track=${tr.readyState} muted=${tr.muted} videoPaused=${$('v').paused}` : 'no camera'; }
document.addEventListener('visibilitychange', () => log(`visibility=${document.visibilityState} ${trackState()}`));
addEventListener('pagehide', (e) => log(`pagehide persisted=${e.persisted}`)); addEventListener('pageshow', (e) => log(`pageshow persisted=${e.persisted} ${trackState()}`));
document.addEventListener('freeze', () => log('freeze')); document.addEventListener('resume', () => log('resume'));
addEventListener('online', () => log('network ONLINE')); addEventListener('offline', () => log('network OFFLINE'));
function db() { return new Promise((res, rej) => { const q = indexedDB.open('mv-probe-marker', 1); q.onupgradeneeded = () => q.result.createObjectStore('m'); q.onsuccess = () => res(q.result); q.onerror = () => rej(q.error); }); }
async function marker(write) {
  try { const d = await db(); const tx = d.transaction('m', write ? 'readwrite' : 'readonly'), st = tx.objectStore('m');
    if (write) st.put({ at: Date.now() }, 'first'); const r = st.get('first'); await new Promise((x) => { tx.oncomplete = x; });
    d.close(); const v = r.result; put('IndexedDB marker (survives close/reload?)', v ? 'OK' : 'NA', v ? `written ${new Date(v.at).toLocaleString()} (${Math.round((Date.now() - v.at) / 1000)} s ago)` : 'no marker yet — press "Ghi dấu", close the browser, reopen this page');
  } catch (e) { put('IndexedDB marker (survives close/reload?)', 'FAIL', e.name); }
}
async function swreg() { try { const r = await navigator.serviceWorker.register('sw.js'); await navigator.serviceWorker.ready; put('probe SW register', 'OK', `scope ${r.scope}`); } catch (e) { put('probe SW register', 'FAIL', `${e.name}: ${e.message}`); } }
async function swun() { try { for (const r of await navigator.serviceWorker.getRegistrations()) if (r.scope.endsWith('/mv-probe/')) await r.unregister(); put('probe SW register', 'INFO', 'probe SW removed'); } catch (e) { put('probe SW unregister', 'FAIL', e.name); } }
$('run').onclick = auto; $('cam').onclick = cam; $('stop').onclick = stop; $('mark').onclick = () => marker(true); $('swreg').onclick = swreg; $('swun').onclick = swun;
$('sel').onclick = () => { $('out').focus(); $('out').select(); };
marker(false).then(auto);
