<#
 Close the phone HTTPS port: recreate the Development `frontend` container WITHOUT the TLS listener, port and mounts. Touches no backend,
 database, volume or other service.
   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\mobile\mobile-down.ps1 [-RemoveCertificates]
 -RemoveCertificates also deletes %USERPROFILE%\.gate-keep-dev-tls (CA + private keys) - only after removing the CA from every phone.
#>
param([switch]$RemoveCertificates, [int]$Port = 443, [string[]]$ComposeArgs = @('-f', 'docker-compose.yml'), [string]$FrontendContainer = 'frontend')
# With `powershell -File` an array arrives as ONE comma-separated string: -ComposeArgs '-p,eh-x,-f,docker-compose.yml'
if ($ComposeArgs.Count -eq 1 -and $ComposeArgs[0] -match ',') { $ComposeArgs = $ComposeArgs[0] -split ',' }
$ErrorActionPreference = "Continue"   # docker writes progress to stderr
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Push-Location $repo
try { docker compose @ComposeArgs up -d --no-deps frontend 2>&1 | ForEach-Object { "$_" } } finally { Pop-Location }
for ($i = 0; $i -lt 40; $i++) { if ((docker inspect -f '{{.State.Health.Status}}' $FrontendContainer) -eq 'healthy') { break }; Start-Sleep 2 }
Write-Output "frontend: $(docker inspect -f '{{.State.Health.Status}}' $FrontendContainer)"
if ($RemoveCertificates) { Remove-Item -Recurse -Force (Join-Path $env:USERPROFILE ".gate-keep-dev-tls"); Write-Output "Certificate directory removed." }
$left = (docker ps --filter "name=^$FrontendContainer$" --format "{{.Ports}}") -match "->8443/tcp"
Write-Output $(if ($left) { "WARNING: frontend still publishes the HTTPS port: $left" } else { "Phone HTTPS port closed (frontend publishes only 5173)." })
