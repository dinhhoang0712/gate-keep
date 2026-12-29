import process from 'node:process'
import fs from 'node:fs'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'
import tailwindcss from '@tailwindcss/vite'
import { checkinPwa } from './checkinPwa.js'

// Opt-in phone/LAN demo (BATCH-07, docs/design/batch-07/scanner-lan-https-demo-vi.md): only when SCANNER_LAN=1.
// Default behaviour is unchanged (localhost only). The LAN mode exposes ONLY this dev server, over HTTPS with a certificate
// whose files live outside the repository, and proxies just the scanner's three routes to the local ticketing service so the
// phone never needs the backend port, CORS changes, or any other API (no actuator, no admin, no payment routes).
const lan = process.env.SCANNER_LAN === '1'

function lanServer() {
  const certFile = process.env.SCANNER_TLS_CERT, keyFile = process.env.SCANNER_TLS_KEY
  if (!certFile || !keyFile) throw new Error('SCANNER_LAN=1 needs SCANNER_TLS_CERT and SCANNER_TLS_KEY (paths outside the repository).')
  const target = process.env.SCANNER_API_TARGET || 'http://localhost:8091'
  return {
    host: true,
    https: { cert: fs.readFileSync(certFile), key: fs.readFileSync(keyFile) },
    proxy: {
      '^/api/checkin(/device/(session|records))?$': {
        target,
        changeOrigin: true,
        configure: (proxy) => proxy.on('proxyReq', (request) => request.removeHeader('origin')),
      },
    },
  }
}

// https://vite.dev/config/
export default defineConfig({
  plugins: [react(), tailwindcss(), checkinPwa()],
  ...(lan ? { server: lanServer() } : {}),
})
