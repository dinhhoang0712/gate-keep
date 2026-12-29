import fs from 'node:fs';
import path from 'node:path';
import { repoRoot } from './batch03Live.mjs';

export const EVIDENCE = path.join(repoRoot, 'docs/qa/ba-v2.1/remediation/BATCH-04/evidence');
export const SHOTS = path.join(EVIDENCE, 'screenshots');
export const VP = { desktop: { width: 1440, height: 900 }, tablet: { width: 768, height: 1024 }, mobile: { width: 390, height: 844 } };

/** Merges this run's entries into screenshot-manifest.json (keyed by id+viewport) and regenerates index.html, so several live specs can contribute. */
export function mergeManifest(entries) {
  fs.mkdirSync(SHOTS, { recursive: true });
  const file = path.join(SHOTS, 'screenshot-manifest.json');
  const old = fs.existsSync(file) ? JSON.parse(fs.readFileSync(file, 'utf8')).screenshots : [];
  const key = (m) => `${m.id}|${m.viewport}`;
  const map = new Map(old.map((m) => [key(m), m]));
  for (const m of entries) map.set(key(m), m);
  const all = [...map.values()].filter((m) => fs.existsSync(path.join(SHOTS, m.file)))
    .sort((a, b) => a.id.localeCompare(b.id) || a.viewport.localeCompare(b.viewport));
  fs.writeFileSync(file, JSON.stringify({ generatedAt: new Date().toISOString(), baseline: 'BA v2.1.1 / BATCH-04 (Standard Dataset v3.0)', screenshots: all }, null, 2));
  const rows = all.map((m) => `<figure><figcaption><b>${m.id}</b> — ${m.scenario}<br><small>${m.viewport} ${m.size} · route <code>${m.route}</code>${m.fixture ? ` · fixture ${m.fixture}` : ''}</small></figcaption><img src="${m.file}" width="480" alt="${m.scenario}"></figure>`).join('');
  fs.writeFileSync(path.join(SHOTS, 'index.html'), `<!doctype html><meta charset="utf-8"><title>BATCH-04 Web screenshots</title><style>body{font:14px system-ui;margin:24px}figure{display:inline-block;vertical-align:top;margin:0 16px 24px 0;max-width:480px}img{border:1px solid #ccc}</style><h1>BATCH-04 Web screenshots</h1><p>${all.length} screenshots. Fixtures named ZZ-E2E are isolated QA data removed after the run; others are Standard Dataset v3.0. No tokens or credentials are rendered.</p>${rows}`);
}
