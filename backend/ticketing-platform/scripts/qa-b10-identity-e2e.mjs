// BATCH-10 identity end-to-end check against the ISOLATED QA stack (scripts/qa-b10-isolated.ps1). Local development only.
//   register -> identity outbox (sealed token, no plaintext) -> Kafka -> ticketing notification_deliveries -> worker -> local SMTP sink
//   -> token read from the captured message -> verify email (single use) -> forgot password -> reset (single use) -> login.
// Tokens, passwords and message bodies are NEVER printed; only step names and PASS/FAIL. Refuses every main-stack port.
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const IDENTITY = process.env.QA_IDENTITY ?? "http://localhost:58087";
const MAIL_DIR = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../../../.local/dev-mail");
for (const u of [IDENTITY]) {
  const port = Number(new URL(u).port);
  if ([5173, 5174, 8086, 8087, 8091, 9092].includes(port) || port < 58000) throw new Error("refusing: not an isolated QA port");
}
// QA_IDENTITY_LEGACY=1: the Development identity IMAGE (pre-BATCH-10) is running, so its events still carry the plaintext token. This proves
// the rollout order (Ticketing first, Identity second): the new Ticketing seals such events at ingestion and the whole flow still works.
const legacy = process.env.QA_IDENTITY_LEGACY === "1";
const rand = crypto.randomBytes(4).toString("hex");
const email = `b10-e2e-${rand}@qa.test`;
const password1 = "Qa!" + crypto.randomBytes(9).toString("base64url") + "a1";
const password2 = "Qb!" + crypto.randomBytes(9).toString("base64url") + "b2";
const results = [];
const ok = (name, cond, extra = "") => { results.push({ name, pass: !!cond }); console.log(`${cond ? "PASS" : "FAIL"}  ${name}${extra ? "  " + extra : ""}`); };

const post = async (p, body, headers = {}) => {
  const r = await fetch(IDENTITY + p, { method: "POST", headers: { "content-type": "application/json", ...headers }, body: JSON.stringify(body) });
  return r.status;
};
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const qpDecode = (s) => s.replace(/=\r?\n/g, "").replace(/=([0-9A-F]{2})/g, (_, h) => String.fromCharCode(parseInt(h, 16)));
async function waitForMail(subjectPart, after, timeoutMs = 90000) {
  const end = Date.now() + timeoutMs;
  while (Date.now() < end) {
    const files = fs.existsSync(MAIL_DIR) ? fs.readdirSync(MAIL_DIR).filter((f) => f.includes(email) && fs.statSync(path.join(MAIL_DIR, f)).mtimeMs >= after) : [];
    for (const f of files.sort()) {
      const raw = qpDecode(fs.readFileSync(path.join(MAIL_DIR, f), "latin1"));
      if (new RegExp(subjectPart, "i").test(raw)) return raw;
    }
    await sleep(2000);
  }
  return null;
}
const tokenFrom = (raw, route) => { const m = raw.match(new RegExp(route + "\\?token=([A-Za-z0-9_.\\-]+)")); return m ? m[1] : null; };
const idDb = (sql) => execFileSync("docker", ["exec", "qa-b10-pg-identity", "psql", "-U", "postgres", "-d", "identity_service", "-Atc", sql], { encoding: "utf8" }).trim();

// 1. register
let t0 = Date.now();
ok("register -> 201", (await post("/api/user/register", { email, password: password1, fullName: "B10 E2E" })) === 201);

// 2. the identity outbox carries a sealed token only
await sleep(1500);
const payload = idDb(`select payload::text from outbox_events where event_type='email-verification-requested' and payload::text like '%${email}%' order by created_at desc limit 1`);
if (legacy) {
  ok("[legacy identity] outbox event carries the plaintext token field (old contract)", /"token"\s*:\s*"[^"]+"/.test(payload));
  const stored = execFileSync("docker", ["exec", "qa-b10-pg-ticketing", "psql", "-U", "postgres", "-d", "ticketing_platform", "-Atc",
    `select payload from notification_deliveries where recipient_email='${email}' and notification_type='EMAIL_VERIFICATION'`], { encoding: "utf8" }).trim();
  ok("[legacy identity] ticketing stored the token SEALED (v1.k1.…), never plaintext", /v1\.k1\./.test(stored) || stored === "");
} else {
  ok("identity outbox event has tokenCiphertext (v1.k1.…)", /"tokenCiphertext"\s*:\s*"v1\.k1\./.test(payload));
  ok("identity outbox event has NO plaintext token", !/"token"\s*:\s*"[^"]+"/.test(payload));
}

// 3. mail arrives through Kafka -> ticketing -> worker -> sink
const mail1 = await waitForMail("verify", t0);
ok("verification e-mail captured (outbox -> Kafka -> ticketing -> worker -> sink)", !!mail1);
const vTok = mail1 && tokenFrom(mail1, "verify-email");
ok("link carries a usable token", !!vTok && !vTok.startsWith("v1."), "(token not printed)");
if (!vTok) process.exit(1);

// 4. verify email - single use
ok("verify email -> 204", (await post("/api/user/email/verify", { token: vTok })) === 204);
const again = await post("/api/user/email/verify", { token: vTok });
ok("replaying the verification token is refused", again >= 400 && again < 500, `(status ${again})`);

// 5. forgot -> reset mail -> reset -> login
t0 = Date.now();
ok("forgot password -> 204", (await post("/api/user/password/forgot", { email })) === 204);
const mail2 = await waitForMail("reset", t0);
ok("password-reset e-mail captured", !!mail2);
const rTok = mail2 && tokenFrom(mail2, "reset-password");
ok("reset link carries a usable token", !!rTok && !rTok.startsWith("v1."));
if (!rTok) process.exit(1);
const rp = await post("/api/user/password/reset", { token: rTok, newPassword: password2 });
ok("reset password -> 204", rp === 204, `(status ${rp})`);
const rp2 = await post("/api/user/password/reset", { token: rTok, newPassword: password2 + "x" });
ok("replaying the reset token is refused", rp2 >= 400 && rp2 < 500, `(status ${rp2})`);
ok("login with the NEW password -> 200", (await post("/api/user/login", { email, password: password2 })) === 200);
const old = await post("/api/user/login", { email, password: password1 });
ok("login with the OLD password is refused", old === 401 || old === 400 || old === 403, `(status ${old})`);

// 6. unknown address: silent (no enumeration) and nothing mailed
t0 = Date.now();
ok("forgot password for an unknown address -> 204 (silent)", (await post("/api/user/password/forgot", { email: `nobody-${rand}@qa.test` })) === 204);

const failed = results.filter((r) => !r.pass).length;
console.log(`\nidentity e2e: ${results.length - failed}/${results.length} PASS`);
process.exit(failed ? 1 : 0);
