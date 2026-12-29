// BATCH-10 QA only: an SMTP sink that ACCEPTS the DATA but never answers it, so a sender is left "mid-send".
// Used to kill the Ticketing process while the worker holds a lease (see docs/qa/batch-10). Never relays anything; bodies are not stored.
// Usage: node qa-b10-smtp-hang.mjs <port> <log-file>      (127.0.0.1 only)
import net from "node:net";
import fs from "node:fs";

const port = Number(process.argv[2]);
const log = process.argv[3];
if (!port || port < 58000 || !log) throw new Error("usage: qa-b10-smtp-hang.mjs <port >= 58000> <log-file>");
const note = (s) => fs.appendFileSync(log, `${new Date().toISOString()} ${s}\n`);

net.createServer((socket) => {
  socket.setEncoding("latin1");
  let buf = "", inData = false, rcpt = "";
  const reply = (s) => socket.write(s + "\r\n");
  reply("220 qa-b10-smtp-hang ESMTP");
  socket.on("error", () => {});
  socket.on("close", () => note("CONNECTION_CLOSED"));
  socket.on("data", (chunk) => {
    buf += chunk;
    let i;
    while ((i = buf.indexOf("\r\n")) >= 0) {
      const line = buf.slice(0, i); buf = buf.slice(i + 2);
      if (inData) {
        if (line === ".") { inData = false; note(`DATA_RECEIVED rcpt=${rcpt} (no reply is ever sent)`); /* hang: never answer */ }
        continue;
      }
      const cmd = line.slice(0, 4).toUpperCase();
      if (cmd === "EHLO" || cmd === "HELO") { socket.write("250-qa-b10\r\n250 8BITMIME\r\n"); }
      else if (cmd === "MAIL") reply("250 OK");
      else if (cmd === "RCPT") { rcpt = (line.match(/<([^>]+)>/) || [])[1] ?? ""; reply("250 OK"); }
      else if (cmd === "DATA") { inData = true; reply("354 go"); }
      else if (cmd === "QUIT") { reply("221 bye"); socket.end(); }
      else reply("250 OK");
    }
  });
}).listen(port, "127.0.0.1", () => note(`LISTENING ${port}`));
