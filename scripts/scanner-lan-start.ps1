<#
 BATCH-07 phone demo, step 2 (opt-in): serve ONLY the frontend on the LAN over HTTPS, with a same-origin proxy limited to the
 scanner routes (POST /api/checkin, GET /api/checkin/device/session, GET /api/checkin/device/records).
 It does NOT change the Windows firewall, does not expose the backend ports, and does not use any tunnel.
 Prerequisite: the backend is already running on localhost:8091 (scripts\start-local.ps1) and scanner-lan-cert.ps1 was run.
 Usage:  powershell -NoProfile -ExecutionPolicy Bypass -File scripts\scanner-lan-start.ps1 [-Port 5174]
 Stop:   Ctrl+C in this window.
#>
param(
    [int]$Port = 5174,
    [string]$TlsDir = (Join-Path $env:USERPROFILE ".gate-keep-dev-tls")
)
$ErrorActionPreference = "Stop"
$cert = Join-Path $TlsDir "scanner-server.crt"; $key = Join-Path $TlsDir "scanner-server.key"
if (-not ((Test-Path $cert) -and (Test-Path $key))) { throw "Run scripts\scanner-lan-cert.ps1 first." }
$env:SCANNER_LAN = "1"; $env:SCANNER_TLS_CERT = $cert; $env:SCANNER_TLS_KEY = $key
$env:VITE_TICKETING_SERVICE_URL = "/"           # same-origin: the browser only ever talks to this dev server
Set-Location (Join-Path $PSScriptRoot "..\frontend")
Write-Output "Serving https://<LAN-IP>:$Port/checkin  (Windows may ask to allow Node.js on the private network; that prompt is yours to answer.)"
npm run dev -- --port $Port --strictPort
