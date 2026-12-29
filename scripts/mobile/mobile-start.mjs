#!/usr/bin/env node
// Phone onboarding helper (PC side). Serves ONLY the PUBLIC CA certificate over plain HTTP on the LAN IP for a short time, writes a start page
// with QR codes (public URLs only - no keys, no tickets) and opens it on the PC screen.
//   node scripts/mobile/mobile-start.mjs --ip 192.168.0.105 [--minutes 15] [--port 8088]
// It exposes /ca.crt and nothing else, never the private key, and exits by itself (or on Ctrl+C).
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import crypto from 'node:crypto';
import { createRequire } from 'node:module';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');
const arg = (n, d) => { const i = process.argv.indexOf(`--${n}`); return i >= 0 ? process.argv[i + 1] : d; };
const ip = arg('ip'), port = Number(arg('port', 8088)), minutes = Number(arg('minutes', 15));
if (!/^\d{1,3}(\.\d{1,3}){3}$/.test(ip || '')) throw new Error('--ip <LAN IPv4> required');
const caFile = path.join(os.homedir(), '.gate-keep-dev-tls', 'gate-keep-dev-ca.crt');
const pem = fs.readFileSync(caFile, 'utf8');
if (!/^-----BEGIN CERTIFICATE-----/.test(pem) || /PRIVATE KEY/.test(pem)) throw new Error('CA file is not a public certificate');
const der = Buffer.from(pem.replace(/-----[^-]+-----|\s/g, ''), 'base64');
const fp = crypto.createHash('sha256').update(der).digest('hex').toUpperCase().match(/../g).join(':');
const server = http.createServer((req, res) => {
  const ok = req.method === 'GET' && req.url.split('?')[0] === '/ca.crt';
  console.log(`${new Date().toISOString().slice(11, 19)} ${req.socket.remoteAddress} ${req.method} ${req.url} -> ${ok ? 200 : 404} ${String(req.headers['user-agent'] || '').slice(0, 70)}`);
  if (!ok) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { 'Content-Type': 'application/x-x509-ca-cert', 'Content-Disposition': 'attachment; filename="gate-keep-dev-ca.crt"', 'Cache-Control': 'no-store' });
  res.end(der);
});
server.listen(port, ip, () => console.log(`CA share: http://${ip}:${port}/ca.crt  (public certificate only; stops in ${minutes} min). SHA-256 ${fp}`));
setTimeout(() => { console.log('time limit reached, stopping CA share'); server.close(); process.exit(0); }, minutes * 60000).unref?.();
const QR = createRequire(path.join(root, 'frontend', 'package.json'))('qrcode');
const img = async (t) => `<img width="260" height="260" src="${await QR.toDataURL(t, { margin: 2, width: 520 })}" alt="">`;
const step = async (n, title, text, url) => `<section><h2>${n}. ${title}</h2><div class="r">${url ? await img(url) : ''}<div>${text}${url ? `<p class="u">${url}</p>` : ''}</div></div></section>`;
const html = `<!doctype html><meta charset="utf-8"><title>Gate-Keep · iPhone start</title><style>body{font:17px system-ui;max-width:900px;margin:16px auto;padding:0 12px}section{border-top:2px solid #ddd;padding:6px 0 14px}.r{display:flex;gap:18px;align-items:center}.u{font:13px monospace;word-break:break-all;color:#555}code{background:#eee;padding:1px 4px}h2{margin:10px 0}</style>
<h1>iPhone · Giai đoạn A (chứng chỉ → trang chẩn đoán → app)</h1><p>Mở <b>app Camera</b> của iPhone, hướng vào từng mã bên dưới, chạm vào đường dẫn hiện ra. Trang này chỉ chứa địa chỉ công khai (không có khóa/vé).</p>
${await step(1, 'Tải chứng chỉ CA', 'Safari hỏi “Trang web đang cố tải xuống một hồ sơ cấu hình” → <b>Cho phép</b> → Đóng.<br>Rồi: <b>Cài đặt → Đã tải về hồ sơ → Cài đặt</b> (nhập mã máy).', `http://${ip}:${port}/ca.crt`)}
<section><h2>2. Bật tin cậy hoàn toàn</h2><p><b>Cài đặt → Cài đặt chung → Giới thiệu → Cài đặt tin cậy chứng chỉ</b> → bật công tắc “Gate-Keep local development CA”. (Không có mục này = nhắn mình số phiên bản iOS.)</p><p class="u">Vân tay SHA-256 của CA: ${fp}</p></section>
${await step(3, 'Mở trang chẩn đoán (Safari)', 'Phải có <b>ổ khóa</b>, không cảnh báo. Bấm lần lượt nút 1 → 2 (cho phép camera) → 3 → 4. Cuối trang: <b>Chọn tất cả → Sao chép</b> và dán cho mình.', `https://${ip}/mv-probe/`)}
${await step(4, 'Mở trang soát vé', 'Chỉ cần mở được trang “Soát vé tại cổng”. Khóa thiết bị sẽ đưa ở Giai đoạn B.', `https://${ip}/checkin`)}`;
const out = path.join(root, '.local', 'runtime', 'mobile'); fs.mkdirSync(out, { recursive: true });
const page = path.join(out, 'mobile-start.html'); fs.writeFileSync(page, html);
spawn('cmd', ['/c', 'start', '', page], { detached: true, stdio: 'ignore' }).unref();
console.log(`start page opened: ${page}`);
