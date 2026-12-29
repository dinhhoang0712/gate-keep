<#
.SYNOPSIS
  Idempotent provisioning of the development object store (RustFS container "object-storage").

.DESCRIPTION
  Creates the private buckets that the implemented features need, a least-privilege policy and ONE application user that
  can only read/write/delete objects in the public-media bucket. Root credentials never leave the container (the script
  uses the container's own RUSTFS_ACCESS_KEY / RUSTFS_SECRET_KEY); the application secret is read from the git-ignored
  .env (OBJECT_STORAGE_APP_ACCESS_KEY / OBJECT_STORAGE_APP_SECRET_KEY) and is never printed.

  Safe to re-run: existing buckets/policy/user are detected and left in place (the user's secret is NOT rotated unless
  -RotateAppSecret is given).

.EXAMPLE
  docker compose up -d object-storage
  ./scripts/object-storage/provision.ps1
#>
[CmdletBinding()]
param(
    [string]$Container = 'object-storage',
    [string]$EnvFile = (Join-Path $PSScriptRoot '..\..\.env'),
    [string[]]$Buckets = @('ticketing-public-media'),
    [string]$PolicyBucket = 'ticketing-public-media',
    [switch]$RotateAppSecret
)
$ErrorActionPreference = 'Stop'

function Read-DotEnv([string]$path) {
    if (-not (Test-Path $path)) { throw "Env file not found: $path (copy .env.example to .env and set the OBJECT_STORAGE_* values)" }
    $map = @{}
    foreach ($line in Get-Content $path) {
        if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') { $map[$Matches[1]] = $Matches[2].Trim() }
    }
    return $map
}

$cfg = Read-DotEnv $EnvFile
foreach ($k in 'OBJECT_STORAGE_APP_ACCESS_KEY', 'OBJECT_STORAGE_APP_SECRET_KEY') {
    if (-not $cfg[$k] -or $cfg[$k] -like 'change-me*') { throw "$k is missing or still a placeholder in $EnvFile" }
}
if ($cfg['OBJECT_STORAGE_APP_SECRET_KEY'].Length -lt 20) { throw 'OBJECT_STORAGE_APP_SECRET_KEY must be at least 20 characters' }

$state = docker inspect -f '{{.State.Health.Status}}' $Container 2>$null
if ($state -ne 'healthy') { throw "Container '$Container' is not healthy (status: '$state'). Run: docker compose up -d object-storage" }

$policyName = 'ticketing-media-rw'
$policy = @{
    Version   = '2012-10-17'
    Statement = @(
        @{ Effect = 'Allow'; Action = @('s3:ListBucket', 's3:GetBucketLocation'); Resource = @("arn:aws:s3:::$PolicyBucket") },
        @{ Effect = 'Allow'; Action = @('s3:GetObject', 's3:PutObject', 's3:DeleteObject'); Resource = @("arn:aws:s3:::$PolicyBucket/*") }
    )
} | ConvertTo-Json -Depth 6 -Compress
$policyB64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($policy))

# The script runs inside the container; the secret is passed through the environment of that single exec only.
$inner = @'
set -e
rc alias set local http://localhost:9000 "$RUSTFS_ACCESS_KEY" "$RUSTFS_SECRET_KEY" >/dev/null
for b in $BUCKETS; do
  if rc ls "local/$b" >/dev/null 2>&1; then echo "bucket $b: exists"; else rc mb "local/$b" >/dev/null && echo "bucket $b: created"; fi
done
echo "$POLICY_B64" | base64 -d > /tmp/policy.json
rc admin policy create local/ ticketing-media-rw /tmp/policy.json >/dev/null && echo "policy: applied"
if rc admin user info local/ "$APP_AK" >/dev/null 2>&1 && [ "$ROTATE" != "1" ]; then
  echo "user: exists (secret unchanged)"
else
  rc admin user add local/ "$APP_AK" "$APP_SK" >/dev/null && echo "user: created/updated"
fi
rc admin policy attach local/ ticketing-media-rw --user "$APP_AK" >/dev/null 2>&1 || true
echo "policy attached to user"
'@
$rotate = if ($RotateAppSecret) { '1' } else { '0' }
# The script travels as base64 inside one environment variable and is decoded in the container: no stdin, no multi-line
# arguments (PowerShell 5.1 mangles both: BOM, CRLF, quoting).
$innerLf = $inner -replace "`r`n", "`n"
$scriptB64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($innerLf))
docker exec -e "SCRIPT_B64=$scriptB64" -e "BUCKETS=$($Buckets -join ' ')" -e "POLICY_B64=$policyB64" -e "APP_AK=$($cfg['OBJECT_STORAGE_APP_ACCESS_KEY'])" `
    -e "APP_SK=$($cfg['OBJECT_STORAGE_APP_SECRET_KEY'])" -e "ROTATE=$rotate" $Container sh -c 'echo "$SCRIPT_B64" | base64 -d | sh'
if ($LASTEXITCODE -ne 0) { throw "Provisioning failed (exit $LASTEXITCODE)" }
Write-Host 'Object storage provisioned. Application credentials come from .env; nothing secret was printed.'
