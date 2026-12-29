// Local-development SMTP sink. Accepts any message on 127.0.0.1 and stores it as an .eml file
// under .local/dev-mail/ (git-ignored). It never relays anything, so no real email can be sent.
// Message bodies (which contain verification/reset links) are NEVER logged - only recipient + subject.
//
// Usage:  node backend/ticketing-platform/scripts/dev-mail-capture.mjs [port=2525]
// Point the app at it:  MAIL_HOST=127.0.0.1 MAIL_PORT=2525 MAIL_SMTP_AUTH=false MAIL_STARTTLS=false
import net from "node:net";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const port = Number(process.argv[2] ?? process.env.DEV_MAIL_PORT ?? 2525);
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../../..");
const outDir = path.join(root, ".local", "dev-mail");
fs.mkdirSync(outDir, { recursive: true });
let seq = 0;

const server = net.createServer((socket) => {
  socket.setEncoding("latin1");
  let buf = "", inData = false, data = "", rcpts = [];
  const reply = (s) => socket.write(s + "\r\n");
  reply("220 dev-mail-capture ESMTP");
  socket.on("data", (chunk) => {
    buf += chunk;
    let i;
    while ((i = buf.indexOf("\r\n")) >= 0) {
      const line = buf.slice(0, i); buf = buf.slice(i + 2);
      if (inData) {
        if (line === ".") {
          inData = false;
          const subject = (/^Subject:\s*(.*)$/im.exec(data) ?? [])[1] ?? "";
          const name = `${new Date().toISOString().replace(/[:.]/g, "-")}-${String(++seq).padStart(4, "0")}-${rcpts[0]?.replace(/[^a-z0-9@._-]/gi, "_") ?? "unknown"}.eml`;
          fs.writeFileSync(path.join(outDir, name), data, "latin1");
          console.log(`captured to=${rcpts.join(",")} subject=${subject.slice(0, 80)}`);
          rcpts = []; data = ""; reply("250 OK captured");
        } else data += (line.startsWith("..") ? line.slice(1) : line) + "\r\n";
        continue;
      }
      const cmd = line.slice(0, 4).toUpperCase();
      if (cmd === "EHLO") { socket.write("250-dev-mail-capture\r\n250 8BITMIME\r\n"); }
      else if (cmd === "HELO") reply("250 dev-mail-capture");
      else if (cmd === "MAIL") reply("250 OK");
      else if (cmd === "RCPT") { rcpts.push((/<([^>]*)>/.exec(line) ?? [])[1] ?? ""); reply("250 OK"); }
      else if (cmd === "DATA") { inData = true; reply("354 End data with <CR><LF>.<CR><LF>"); }
      else if (cmd === "RSET") { rcpts = []; data = ""; reply("250 OK"); }
      else if (cmd === "NOOP") reply("250 OK");
      else if (cmd === "QUIT") { reply("221 Bye"); socket.end(); }
      else reply("502 Command not implemented");
    }
  });
  socket.on("error", () => {});
});
server.listen(port, "127.0.0.1", () => console.log(`dev-mail-capture listening on 127.0.0.1:${port}, storing to ${outDir}`));
