#!/usr/bin/env node
// BATCH-08 Offline Scanner Lab: reproducible offline demo and failure scenarios against the ISOLATED qa-b08-live stack; `--target dev` (Owner-authorized, BATCH-08 Dev deployment) runs the same labelled, additive scenarios on Dev.
//   node scripts/scanner-lab/offline-lab.mjs list
//   node scripts/scanner-lab/offline-lab.mjs run <scenario> [--browser edge|firefox|webkit] [--headed]
//   node scripts/scanner-lab/offline-lab.mjs dataset <apply|validate|dry-run>
// Each scenario creates its own labelled event, tickets, device and authority through the real application APIs (no mocks, no SQL writes), drives a
// real browser against the NGINX production build, and asserts server-side invariants. It refuses any target other than the isolated stack.
import { spawnSync } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');
const SCENARIOS = {
  'offline-basic': ['LIVE-1', 'prepare, offline admit/deny/duplicate/wrong-event/forged scans, reload with queue preserved, reconnect, sync, replay, close (E1), central audit'],
  'lost-response': ['LIVE-2', 'the server commits but the device never hears; then a partial acknowledgement: no duplicate, no lost item'],
  revoked: ['LIVE-3', 'device revoked: batch refused, queue preserved, administrator recovery for review, only cessation (E2) closes'],
  pending: ['LAB-PENDING', 'offline scans stay PENDING in a persistent browser profile (queue closed with the browser); the server knows nothing yet'],
  flush: ['LAB-FLUSH', 'reopen the profile left by `pending`: the queue survived, the real synchronisation decides every item exactly once'],
  expired: ['LIVE-4', 'authority ended: late delivery reconciled only up to the boundary; sync never revives the authority'],
};
const [cmd, arg] = process.argv.slice(2);
const DEV = process.argv.includes('--target') && flag0('target') === 'dev';
function flag0(n) { const i = process.argv.indexOf(`--${n}`); return i >= 0 ? process.argv[i + 1] : undefined; }
const flag = (n, d) => { const i = process.argv.indexOf(`--${n}`); return i >= 0 ? process.argv[i + 1] : d; };
if (cmd === 'list' || !cmd) { for (const [k, [id, d]] of Object.entries(SCENARIOS)) console.log(`${k.padEnd(14)} ${id}  ${d}`); process.exit(0); }
if (cmd === 'dataset') {
  const r = spawnSync('node', [path.join(root, 'backend/ticketing-platform/scripts/seed-offline-dataset-v7.mjs'), arg || 'dry-run', ...(DEV ? ['--target', 'dev', ...(process.argv.includes('--owner-authorized') ? ['--owner-authorized'] : [])] : ['--web', 'http://localhost:56173'])], { stdio: 'inherit' });
  process.exit(r.status ?? 1);
}
if (cmd === 'run' && SCENARIOS[arg]) {
  const env = { ...process.env, B08_LIVE: '1', ...(DEV ? { B08_TARGET: 'dev', B08_DEV_PG: 'postgres' } : {}), B08_BROWSERS: flag('browser', 'edge'), B08_HEADED: process.argv.includes('--headed') ? '1' : '0' };
  if (process.argv.includes('--headed')) process.argv.push('--headed');
  const args = ['playwright', 'test', '-c', 'playwright.b08-live.config.mjs', '-g', SCENARIOS[arg][0], '--reporter=list', ...(process.argv.includes('--headed') && !/^LAB-/.test(SCENARIOS[arg][0]) ? ['--headed'] : [])];
  const r = spawnSync(process.platform === 'win32' ? 'npx.cmd' : 'npx', args, { cwd: path.join(root, 'frontend'), env, stdio: 'inherit', shell: process.platform === 'win32' });
  process.exit(r.status ?? 1);
}
console.error('usage: list | run <scenario> | dataset <mode>'); process.exit(2);
