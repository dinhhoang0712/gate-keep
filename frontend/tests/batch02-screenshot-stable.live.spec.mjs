import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { psql, stableAccount, uiLogin } from './helpers/batch02Live.mjs';

// One representative Admin User List capture over the stable 120-account Standard Dataset (no temporary QA accounts).
// Appends to the existing screenshot manifest/gallery instead of re-running the whole campaign. Opt-in: RUN_SCREENSHOTS=1.
test.skip(process.env.RUN_LIVE_TESTS !== '1' || process.env.RUN_SCREENSHOTS !== '1', 'set RUN_LIVE_TESTS=1 RUN_SCREENSHOTS=1');
const OUT = path.resolve(import.meta.dirname, '../../docs/qa/ba-v2.1/remediation/BATCH-02/evidence/screenshots');

test('SS02-09 stable: admin user list over exactly 120 accounts, "Tham gia" column visible', async ({ page }) => {
  expect(psql('identity', "SELECT count(*) FROM users")).toBe('120');
  expect(psql('identity', "SELECT count(*) FROM users WHERE email LIKE '%@qa.local'")).toBe('0');
  await page.setViewportSize({ width: 1440, height: 900 });
  const a = stableAccount('ADMIN'); await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
  await page.goto('/admin/users');
  await expect(page.getByRole('columnheader', { name: 'Tham gia' })).toBeVisible();
  await expect(page.locator('.au-footer')).toContainText(/của\s*120/);
  await expect(page.locator('body')).toContainText('120');
  expect(await page.locator('body').innerText()).not.toMatch(/eyJ[A-Za-z0-9_-]{10,}\./);
  const file = 'SS02-09-admin-user-list-stable-120-desktop.png';
  await page.screenshot({ path: path.join(OUT, file) });
  const mf = path.join(OUT, 'screenshot-manifest.json'); const m = JSON.parse(fs.readFileSync(mf, 'utf8'));
  m.screenshots = m.screenshots.filter((s) => s.file !== file);
  const entry = { id: 'SS02-09', scenario: 'Admin user list over the stable 120-account Standard Dataset (no temporary QA accounts); "Tham gia" column visible', route: '/admin/users', viewport: 'desktop', size: '1440x900', fr: 'FR-IDN-10', ac: 'AC-IDN-10-01', tc: 'TC-IDN-10-01', capturedAt: new Date().toISOString(), file };
  m.screenshots.push(entry); fs.writeFileSync(mf, JSON.stringify(m, null, 2));
  const gal = path.join(OUT, 'index.html'); let h = fs.readFileSync(gal, 'utf8');
  h = h.replace(/<figure id="SS02-09-admin-user-list-stable-120-desktop\.png">[\s\S]*?<\/figure>\n?/, '');
  const fig = `<figure id="${file}"><figcaption><b>SS02-09</b> — ${entry.scenario}<br><small>desktop 1440x900 · route <code>/admin/users</code> · FR-IDN-10 / AC-IDN-10-01 / TC-IDN-10-01 · ${entry.capturedAt}</small></figcaption><a href="${file}"><img loading="lazy" src="${file}" alt="SS02-09 stable 120 accounts"></a></figure>\n`;
  h = h.replace(/(<figure id="SS02-09-admin-user-list-desktop\.png">[\s\S]*?<\/figure>\n?)/, `$1${fig}`);
  h = h.replace(/BATCH-02 Web screenshots \(\d+\)/, `BATCH-02 Web screenshots (${m.screenshots.length})`);
  fs.writeFileSync(gal, h);
});
