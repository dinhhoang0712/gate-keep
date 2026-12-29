// F8-21 regression: the generated service worker must only precache files that exist in the real production build.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { build } from 'vite';
import { checkinPwa } from '../checkinPwa.js';

const outDir = fs.mkdtempSync(path.join(os.tmpdir(), 'checkin-pwa-build-'));
test.after(() => fs.rmSync(outDir, { recursive: true, force: true }));

test('F8-21: every precached URL exists in the real production build output', async () => {
  await build({ configFile: path.resolve('vite.config.js'), logLevel: 'silent', build: { outDir, emptyOutDir: true, write: true } });
  const sw = fs.readFileSync(path.join(outDir, 'checkin-sw.js'), 'utf8');
  const list = JSON.parse(/const ASSETS = (\[.*?\]);/s.exec(sw)[1]);
  assert.ok(list.length > 5);
  assert.deepEqual(list.filter((u) => u !== '/checkin' && !fs.existsSync(path.join(outDir, u.slice(1)))), []);
  assert.equal(list.some((u) => u.startsWith('/api')), false, 'API paths must never be precached');
  assert.ok(list.includes('/checkin') && list.includes('/checkin.webmanifest'));
  // only same-origin GET of the shell and listed build assets is handled; everything else (API, credentials) is left to the network
  assert.match(sw, /event\.request\.method !== 'GET' \|\| url\.origin !== self\.location\.origin\) return/);
  assert.doesNotMatch(sw, /\/api/);
});

test('F8-21: build guard fails the build when the precache list names a missing file', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'checkin-pwa-guard-'));
  try {
    fs.writeFileSync(path.join(dir, 'checkin-sw.js'), 'const ASSETS = ["/checkin","/assets/missing.js"];');
    assert.throws(() => checkinPwa().writeBundle({ dir }), /not written: \/assets\/missing\.js/);
    fs.mkdirSync(path.join(dir, 'assets')); fs.writeFileSync(path.join(dir, 'assets', 'missing.js'), '');
    assert.doesNotThrow(() => checkinPwa().writeBundle({ dir }));
  } finally { fs.rmSync(dir, { recursive: true, force: true }); }
});
