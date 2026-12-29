// Helpers for the BATCH-03 live Web verification (real Identity/Ticketing/PostgreSQL/RustFS). No credentials are stored:
// seed passwords come from SEED_*_PASSWORD in the process environment or the git-ignored root .env (never printed).
import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';

export const repoRoot = path.resolve(import.meta.dirname, '..', '..', '..');
export const EVIDENCE = path.join(repoRoot, 'docs/qa/ba-v2.1/remediation/BATCH-03/evidence');
export const BANNERS = path.join(repoRoot, 'docs/design/batch-03/standard-dataset-v2/assets/banners');
export const TEST_PREFIX = 'ZZ-E2E';

export function loadSeedEnv() {
  const file = path.join(repoRoot, '.env');
  if (!fs.existsSync(file)) return;
  for (const line of fs.readFileSync(file, 'utf8').split(/\r?\n/)) {
    const m = /^(SEED_[A-Z]+_PASSWORD)=(.*)$/.exec(line);
    if (m && !process.env[m[1]]) process.env[m[1]] = m[2].trim();
  }
}
loadSeedEnv();

export const account = (email, group) => {
  const password = process.env[`SEED_${group}_PASSWORD`];
  if (!password) throw new Error(`SEED_${group}_PASSWORD is not available`);
  return { email, password };
};
export const ORGANIZER_A = () => account('nga.do@hanoilive.local', 'ORGANIZER');
export const ORGANIZER_B = () => account('trung.tran@techconnect.local', 'ORGANIZER');
export const ADMIN = () => account('nam.vo@reliableticket.local', 'ADMIN');

export const sql = (query) => execFileSync('docker', ['exec', 'postgres-ticketing-platform', 'psql', '-U', 'postgres', '-d', 'ticketing_platform', '-tAc', query], { encoding: 'utf8' }).trim();

/** Removes ONLY records created by this test run (name prefix ZZ-E2E): events, their ticket types, image metadata and objects. */
export function cleanupTestData(sinceIso) {
  if (!/^\d{4}-\d{2}-\d{2}T[\d:.]+Z$/.test(sinceIso)) throw new Error('cleanupTestData needs the run start time (ISO, UTC)');
  const imageIds = sql(`SELECT regexp_replace(banner_url, '^.*/api/event-images/', '') FROM events WHERE name LIKE '${TEST_PREFIX}%' AND banner_url LIKE '%/api/event-images/%'`).split(/\r?\n/).filter((x) => /^[0-9a-f-]{36}$/.test(x));
  const unfinished = sql(`SELECT image_id FROM event_images WHERE uploaded_by IN ('nga.do@hanoilive.local','trung.tran@techconnect.local') AND created_at >= '${sinceIso}' AND image_id::text NOT IN (SELECT regexp_replace(banner_url, '^.*/api/event-images/', '') FROM events WHERE banner_url LIKE '%/api/event-images/%')`).split(/\r?\n/).filter((x) => /^[0-9a-f-]{36}$/.test(x));
  const all = [...new Set([...imageIds, ...unfinished])];
  sql(`DELETE FROM event_views WHERE event_id IN (SELECT event_id FROM events WHERE name LIKE '${TEST_PREFIX}%')`);
  sql(`DELETE FROM tickets WHERE event_id IN (SELECT event_id FROM events WHERE name LIKE '${TEST_PREFIX}%')`);
  sql(`DELETE FROM ticket_types WHERE event_id IN (SELECT event_id FROM events WHERE name LIKE '${TEST_PREFIX}%')`);
  sql(`DELETE FROM events WHERE name LIKE '${TEST_PREFIX}%'`);
  for (const id of all) {
    const keys = sql(`SELECT object_key || ' ' || COALESCE(thumbnail_object_key,'') FROM event_images WHERE image_id='${id}'`).split(' ').filter(Boolean);
    for (const key of keys) {
      if (!/^events\/[0-9a-f-]{36}\/(banner|thumbnail)\.jpg$/.test(key)) continue;
      const script = `rc alias set cleanup http://localhost:9000 "$RUSTFS_ACCESS_KEY" "$RUSTFS_SECRET_KEY" >/dev/null 2>&1; rc rm cleanup/ticketing-public-media/${key} >/dev/null 2>&1; true`;
      execFileSync('docker', ['exec', 'object-storage', 'sh', '-c', script]);
    }
    sql(`DELETE FROM event_images WHERE image_id='${id}'`);
  }
  return all.length;
}
