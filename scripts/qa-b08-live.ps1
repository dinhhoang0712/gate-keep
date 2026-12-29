<#
 BATCH-08 live-integration stack (isolated). Local development only.
   .\scripts\qa-b08-live.ps1 -Action up|status|down
 Creates compose project qa-b08-live (images qa-b08/*:live, ports 56173 web/NGINX, 56091 ticketing, 56087 identity, 57436 postgres, 56092 kafka).
 Generates a throw-away .env and the dedicated bundle-signing key under %TEMP%\qa-b08 (never in the repository, never committed).
 'down' removes ONLY the qa-b08-live project (containers, network, its own volumes) - never Development, BATCH-12 QA or any other container.
#>
param([Parameter(Mandatory)][ValidateSet("up", "status", "down")][string]$Action)
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$dir = Join-Path $env:TEMP "qa-b08"; New-Item -ItemType Directory -Force $dir | Out-Null
$envFile = Join-Path $dir "stack.env"; $keyDir = Join-Path $dir "keys"; $project = "qa-b08-live"
$compose = @("compose", "-p", $project, "--env-file", $envFile, "-f", (Join-Path $root "docker-compose.yml"), "-f", (Join-Path $root "docker/qa/compose.b08.yml"))
if ($Action -eq "status") { docker ps -a --filter "label=com.docker.compose.project=$project" --format "{{.Names}}  {{.Status}}  {{.Ports}}"; return }
if ($Action -eq "down") {
    if (-not (Test-Path $envFile)) { Write-Output "nothing to do"; return }
    $env:B08_KEY_DIR = $keyDir; & docker @compose down -v --remove-orphans; return
}
foreach ($p in 56173, 56091, 56087, 57436, 56092, 56000) { if (Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue) { throw "port $p is in use" } }
function New-Secret([int]$n = 24) { -join ((48..57) + (65..90) + (97..122) | Get-Random -Count $n | ForEach-Object { [char]$_ }) }
if (-not (Test-Path $envFile)) {
    $lines = Get-Content (Join-Path $root ".env.example") | ForEach-Object {
        if ($_ -match '^(VITE_USER_SERVICE_URL|VITE_TICKETING_SERVICE_URL|FRONTEND_BASE_URL)=') { ($_ -split '=')[0] + '=http://localhost:56173' }
        elseif ($_ -match '^CORS_ALLOWED_ORIGINS=') { 'CORS_ALLOWED_ORIGINS=http://localhost:56173' }
        elseif ($_ -match '^TICKETING_REQUIRE_VERIFIED_EMAIL=') { 'TICKETING_REQUIRE_VERIFIED_EMAIL=false' }
        elseif ($_ -match '^(SEED_[A-Z]+_PASSWORD)=') { ($_ -split '=')[0] + '=Qa!' + (New-Secret 14) }
        elseif ($_ -match '^[A-Z_]*(PASSWORD|SECRET|CREDENTIAL)[A-Z_]*=' -and $_ -notmatch '^(MAIL_|VNPAY_)') { ($_ -split '=')[0] + '=' + (New-Secret 32) }
        else { $_ }
    }
    $lines | Set-Content $envFile -Encoding ascii
}
New-Item -ItemType Directory -Force $keyDir | Out-Null
$pem = Join-Path $keyDir "bundle-key.pem"
if (-not (Test-Path $pem)) {
    # Node's crypto writes a PKCS#8 PEM (Windows PowerShell 5.1 has no ExportPkcs8PrivateKey).
    node -e "const c=require('node:crypto');require('node:fs').writeFileSync(process.argv[1],c.generateKeyPairSync('rsa',{modulusLength:2048}).privateKey.export({type:'pkcs8',format:'pem'}))" $pem
}
$env:B08_KEY_DIR = $keyDir
& docker @compose up -d --build
