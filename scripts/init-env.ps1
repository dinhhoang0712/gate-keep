# Windows PowerShell twin of scripts/init-env.sh (needs only PowerShell and Docker Desktop; no openssl).
# Creates .env from .env.example and generates NOTIFICATION_TOKEN_KEY (32 random bytes, base64). Never overwrites an existing .env or key.
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
if (Test-Path .env) { Write-Host '.env already exists - left untouched' } else { Copy-Item .env.example .env; Write-Host 'created .env from .env.example' }
$text = [System.IO.File]::ReadAllText((Resolve-Path .env))
if ($text -match '(?m)^NOTIFICATION_TOKEN_KEY=GENERATE_WITH.*$') {
  $bytes = New-Object byte[] 32; [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
  $key = [Convert]::ToBase64String($bytes)
  $text = [regex]::Replace($text, '(?m)^NOTIFICATION_TOKEN_KEY=GENERATE_WITH.*$', "NOTIFICATION_TOKEN_KEY=$key")
  [System.IO.File]::WriteAllText((Resolve-Path .env), $text, (New-Object System.Text.UTF8Encoding($false)))
  Write-Host 'generated NOTIFICATION_TOKEN_KEY (not printed)'
} else { Write-Host 'NOTIFICATION_TOKEN_KEY already set' }
Write-Host 'Next: docker compose up -d --build   (then: the demo dataset loads automatically when DEMO_SEED_ENABLED=true)'
