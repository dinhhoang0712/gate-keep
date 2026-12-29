#!/usr/bin/env node
// Checks an EXTERNAL mail credential file (e.g. D:\Dev\project-secrets\resend.env) for the variables live SMTP mode needs.
// It prints variable NAMES and OK/MISSING only - never a value - and never contacts any server.
//   node backend/ticketing-platform/scripts/check-mail-env.mjs D:\Dev\project-secrets\resend.env
import fs from 'node:fs';
const file = process.argv[2];
if (!file) { console.error('usage: check-mail-env.mjs <path to env file>'); process.exit(2); }
if (!fs.existsSync(file)) { console.log(JSON.stringify({ file, result: 'BLOCKED_EXTERNAL_CONFIGURATION', reason: 'file not found' })); process.exit(1); }
const vars = Object.fromEntries(fs.readFileSync(file, 'utf8').split(/\r?\n/).filter((l) => /^[A-Z0-9_]+=/.test(l)).map((l) => [l.slice(0, l.indexOf('=')), l.slice(l.indexOf('=') + 1).trim()]));
const want = {
  MAIL_HOST: (v) => v === 'smtp.resend.com', MAIL_PORT: (v) => v === '587', MAIL_USERNAME: (v) => v === 'resend',
  MAIL_PASSWORD: (v) => v.length >= 20, MAIL_FROM: (v) => /@/.test(v) && !/@example\./.test(v), MAIL_STARTTLS_REQUIRED: (v) => v === 'true',
  MAIL_RECIPIENT_ALLOWLIST: (v) => v.split(',').filter((x) => /@/.test(x)).length > 0, NOTIFICATION_TOKEN_KEY: (v) => Buffer.from(v, 'base64').length === 32,
};
const report = Object.fromEntries(Object.entries(want).map(([k, ok]) => [k, k in vars ? (ok(vars[k]) ? 'OK' : 'PRESENT_BUT_INVALID') : 'MISSING']));
const bad = Object.values(report).some((v) => v !== 'OK');
console.log(JSON.stringify({ file, result: bad ? 'BLOCKED_EXTERNAL_CONFIGURATION' : 'READY_FOR_OWNER_APPROVED_SMOKE', variables: report }, null, 2));
process.exit(bad ? 1 : 0);
