<#
 Let a phone use the Development `frontend` container over trusted HTTPS (camera + Service Worker need HTTPS). One container, no gateway:
 frontend/nginx.conf includes an optional TLS listener (8443 inside the container) that this script mounts together with the server certificate.
   phone  -- https://<LAN-IP>/checkin (443) --> frontend container (TLS listener, exact-path allow-list) --> its own 8080 --> backend
   PC     -- http://localhost:5173 (unchanged)
 Running it RECREATES the `frontend` container (backend, database and volumes are untouched; localhost:5173 is back in seconds).
 Default: bound to 127.0.0.1 (PC-side verification). -Lan binds to this PC's private LAN IP so phones can connect.
   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\mobile\mobile-up.ps1 [-Lan] [-Port 443] [-AcknowledgeExposedBackend]
 Undo: scripts\mobile\mobile-down.ps1  (recreates `frontend` without the HTTPS port). A later plain `docker compose up -d` does the same.
 Prerequisite: the Development stack is running and healthy; VITE_*_SERVICE_URL=/ in .env (relative API URLs).
#>
# Optional, for a stack that is not the default one (other project name, renamed containers): -ComposeArgs '-p,eh-x,-f,docker-compose.yml,-f,overlay.yml' -FrontendContainer x-frontend ...
param([switch]$Lan, [int]$Port = 443, [switch]$AcknowledgeExposedBackend, [string[]]$ComposeArgs = @('-f', 'docker-compose.yml'),
      [string]$FrontendContainer = 'frontend', [string]$TicketingContainer = 'ticketing-platform', [string]$IdentityContainer = 'identity-service')
# With `powershell -File` an array arrives as ONE comma-separated string: -ComposeArgs '-p,eh-x,-f,docker-compose.yml'
if ($ComposeArgs.Count -eq 1 -and $ComposeArgs[0] -match ',') { $ComposeArgs = $ComposeArgs[0] -split ',' }
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$cert = & (Join-Path $PSScriptRoot "mobile-cert.ps1")
$cert | Where-Object { $_ -notmatch '^MOBILE_' } | ForEach-Object { Write-Output $_ }
$tls = ($cert | Where-Object { $_ -like 'MOBILE_TLS_DIR=*' }) -replace '^MOBILE_TLS_DIR=', ''
$ip = ($cert | Where-Object { $_ -like 'MOBILE_LAN_IP=*' }) -replace '^MOBILE_LAN_IP=', ''
foreach ($svc in $TicketingContainer, $FrontendContainer) {
    $state = docker inspect -f '{{.State.Health.Status}}' $svc 2>$null
    if ($state -ne 'healthy') { throw "Backend container '$svc' is not healthy ($state)." }
}
# Relative API URLs: with an absolute http://localhost:5173 baked into the bundle a phone cannot reach the API.
$envFile = Join-Path $repo '.env'
if (Test-Path $envFile) {
    $abs = Select-String -Path $envFile -Pattern '^VITE_(USER|TICKETING)_SERVICE_URL=(?!/\s*$)(.+)$' | ForEach-Object { $_.Line.Split('=')[0] }
    if ($abs) { throw ".env sets $($abs -join ', ') to an absolute URL. Set both to / (see .env.example), then run this script again." }
}
if ($Lan) {
    # Gate: the backend API ports must not be reachable from the LAN next to this listener.
    $exposed = @()
    foreach ($svc in $IdentityContainer, $TicketingContainer) {
        $bindings = docker inspect -f '{{range $p, $b := .NetworkSettings.Ports}}{{range $b}}{{.HostIp}}:{{.HostPort}} {{end}}{{end}}' $svc 2>$null
        foreach ($b in ($bindings -split '\s+' | Where-Object { $_ })) { if ($b -notmatch '^(127\.0\.0\.1|::1):') { $exposed += "$svc $b" } }
    }
    if ($exposed.Count -gt 0 -and -not $AcknowledgeExposedBackend) {
        Write-Output "BLOCKED: backend ports are published beyond loopback:`n  $($exposed -join "`n  ")"
        throw "Refusing -Lan. Recreate the Development backend with loopback binds (API_BIND_ADDRESS=127.0.0.1), or pass -AcknowledgeExposedBackend to proceed knowingly on a trusted private network."
    }
    if ($exposed.Count -gt 0) { Write-Output "WARNING (acknowledged): backend ports exposed to the LAN: $($exposed -join ', ')" }
    $profile = (Get-NetConnectionProfile | Where-Object { (Get-NetIPAddress -InterfaceIndex $_.InterfaceIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue).IPAddress -eq $ip }).NetworkCategory
    if ($profile -ne 'Private') { throw "Network profile of $ip is '$profile', not Private. Refusing to open the HTTPS port on a non-private network." }
    $env:MOBILE_BIND_ADDRESS = $ip
} else { $env:MOBILE_BIND_ADDRESS = "127.0.0.1" }
# The port must be free unless this very frontend already publishes it.
$mine = (docker ps --filter "name=^$FrontendContainer$" --format "{{.Ports}}") -match "->8443/tcp"
if (-not $mine -and (netstat -ano | Select-String ":$Port\s.*LISTENING")) { throw "Port $Port is already in use by another program. Free it or pass -Port <other>." }
# Runtime mount: ONLY the TLS listener config + server certificate/key (never the CA private key).
$runtime = Join-Path $tls 'nginx'
New-Item -ItemType Directory -Force $runtime | Out-Null
Copy-Item (Join-Path $repo 'docker\mobile\mobile-https.conf') (Join-Path $runtime 'mobile.conf') -Force
Copy-Item (Join-Path $tls 'scanner-server.crt') (Join-Path $runtime 'scanner-server.crt') -Force
Copy-Item (Join-Path $tls 'scanner-server.key') (Join-Path $runtime 'scanner-server.key') -Force
$env:MOBILE_HTTPS_PORT = "$Port"; $env:MOBILE_RUNTIME_DIR = $runtime
Push-Location $repo
$ErrorActionPreference = "Continue"   # docker writes progress to stderr
try {
    docker compose @ComposeArgs -f docker/mobile/compose.mobile.override.yml up -d --build --no-deps frontend 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE -ne 0) { throw "docker compose up frontend failed" }
} finally { Pop-Location; $ErrorActionPreference = "Stop" }
for ($i = 0; $i -lt 40; $i++) { if ((docker inspect -f '{{.State.Health.Status}}' $FrontendContainer) -eq 'healthy') { break }; Start-Sleep 2 }
if ((docker inspect -f '{{.State.Health.Status}}' $FrontendContainer) -ne 'healthy') { throw "frontend is not healthy after recreate. Run mobile-down.ps1 and check: docker logs frontend" }
$base = if ($Port -eq 443) { "https://$ip" } else { "https://${ip}:$Port" }
Write-Output "Phone: $base/checkin   (PC: http://localhost:5173 unchanged; HTTPS bound to $($env:MOBILE_BIND_ADDRESS))"
if ($Lan) { Write-Output "LAN exposure ON: only port $Port is published for HTTPS. Windows may prompt for Docker: answer Private networks only. Run mobile-down.ps1 when finished." }
$env:NODE_NO_WARNINGS = "1"
$ErrorActionPreference = "Continue"
$resolve = if ($Lan) { @() } else { @('--resolve', '127.0.0.1') }   # loopback-only: the LAN address is not listening
node (Join-Path $PSScriptRoot 'mobile-verify.mjs') --url $base --ca (Join-Path $tls 'gate-keep-dev-ca.crt') @resolve 2>&1 | Select-Object -Last 6 | ForEach-Object { "$_" }
