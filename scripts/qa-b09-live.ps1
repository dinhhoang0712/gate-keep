<#
 BATCH-09 live-integration stack (isolated). Local development only.
   .\scripts\qa-b09-live.ps1 -Action up|status|down
 Compose project qa-b09-live (images qa-b09/*:live; web 58173, ticketing 58091, identity 58087, postgres 58436, kafka 58092, storage 58000).
 Generates a throw-away .env under %TEMP%\qa-b09 (never in the repository). MOCK/FREE payments only: VNPay and Force Outcome stay off (.env.example defaults).
 TICKETING_REQUIRE_VERIFIED_EMAIL=false here only so dataset buyers can reserve without a mailbox; the 403 rule is covered by a unit test.
 'down' removes ONLY the qa-b09-live project (containers, network, its own volumes).
#>
param([Parameter(Mandatory)][ValidateSet("up", "status", "down")][string]$Action)
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$dir = Join-Path $env:TEMP "qa-b09"; New-Item -ItemType Directory -Force $dir | Out-Null
$envFile = Join-Path $dir "stack.env"; $project = "qa-b09-live"
$compose = @("compose", "-p", $project, "--env-file", $envFile, "-f", (Join-Path $root "docker-compose.yml"), "-f", (Join-Path $root "docker/qa/compose.b09.yml"))
if ($Action -eq "status") { docker ps -a --filter "label=com.docker.compose.project=$project" --format "{{.Names}}  {{.Status}}  {{.Ports}}"; return }
if ($Action -eq "down") {
    if (-not (Test-Path $envFile)) { Write-Output "nothing to do"; return }
    & docker @compose down -v --remove-orphans; return
}
foreach ($p in 58173, 58091, 58087, 58436, 58092, 58000) { if (Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue) { throw "port $p is in use" } }
function New-Secret([int]$n = 24) { -join ((48..57) + (65..90) + (97..122) | Get-Random -Count $n | ForEach-Object { [char]$_ }) }
if (-not (Test-Path $envFile)) {
    $lines = Get-Content (Join-Path $root ".env.example") | ForEach-Object {
        if ($_ -match '^(VITE_USER_SERVICE_URL|VITE_TICKETING_SERVICE_URL|FRONTEND_BASE_URL)=') { ($_ -split '=')[0] + '=http://localhost:58173' }
        elseif ($_ -match '^CORS_ALLOWED_ORIGINS=') { 'CORS_ALLOWED_ORIGINS=http://localhost:58173' }
        elseif ($_ -match '^TICKETING_REQUIRE_VERIFIED_EMAIL=') { 'TICKETING_REQUIRE_VERIFIED_EMAIL=false' }
        elseif ($_ -match '^(SEED_[A-Z]+_PASSWORD)=') { ($_ -split '=')[0] + '=Qa!' + (New-Secret 14) }
        elseif ($_ -match '^[A-Z_]*(PASSWORD|SECRET|CREDENTIAL)[A-Z_]*=' -and $_ -notmatch '^(MAIL_|VNPAY_)') { ($_ -split '=')[0] + '=' + (New-Secret 32) }
        else { $_ }
    }
    $lines | Set-Content $envFile -Encoding ascii
}
& docker @compose up -d --build
