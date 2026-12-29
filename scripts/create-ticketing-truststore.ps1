<#
.SYNOPSIS
  Creates the local JVM truststore used by scripts/start-local.ps1 for the ticketing service.

.DESCRIPTION
  Older JDK cacerts lack "Sectigo Public Server Authentication Root R46", the root of the chain used by
  sandbox.vnpayment.vn (ZeroSSL). This copies the JDK cacerts and adds that PUBLIC root, taken from the Windows
  certificate store and accepted only if its SHA-256 matches the pinned fingerprint. TLS verification is never disabled.
  The output lives under .local/runtime/ (git-ignored) and is never committed. It contains no secret.
  The store password is the JDK default "changeit" (public), matching start-local.ps1.
#>
param(
    [string]$Output = (Join-Path (Resolve-Path (Join-Path $PSScriptRoot "..")).Path ".local\runtime\ticketing-truststore.jks"),
    [string]$JavaHome = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "C:\Program Files\Java\jdk-21" }),
    [switch]$Force
)
$ErrorActionPreference = "Stop"
$pinnedSha256 = "7BB647A62AEEAC88BF257AA522D01FFEA395E0AB45C73F93F65654EC38F25A06"
if ((Test-Path $Output) -and -not $Force) { Write-Host "Truststore already exists: $Output (use -Force to rebuild)"; exit 0 }
$cacerts = Join-Path $JavaHome "lib\security\cacerts"
$keytool = Join-Path $JavaHome "bin\keytool.exe"
if (-not (Test-Path $cacerts) -or -not (Test-Path $keytool)) { throw "JDK not found at $JavaHome (set JAVA_HOME)" }
$sha = [Security.Cryptography.SHA256]::Create()
$cert = Get-ChildItem Cert:\ -Recurse -ErrorAction SilentlyContinue | Where-Object { $_.PSIsContainer -eq $false -and $_.Subject -like "*Sectigo Public Server Authentication Root R46*" } |
    Where-Object { ([BitConverter]::ToString($sha.ComputeHash($_.RawData)) -replace "-", "") -eq $pinnedSha256 } | Select-Object -First 1
if (-not $cert) { throw "Sectigo R46 root with SHA-256 $pinnedSha256 was not found in the Windows certificate store" }
$tmp = Join-Path ([IO.Path]::GetTempPath()) ("sectigo-r46-" + [Guid]::NewGuid().ToString("N") + ".cer")
try {
    [IO.File]::WriteAllBytes($tmp, $cert.RawData)
    New-Item -ItemType Directory -Force -Path (Split-Path $Output) | Out-Null
    Copy-Item -Force $cacerts $Output
    & $keytool -importcert -noprompt -trustcacerts -alias sectigo-r46-root -file $tmp -keystore $Output -storepass changeit | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "keytool import failed" }
} finally { Remove-Item -Force $tmp -ErrorAction SilentlyContinue }
Write-Host "Truststore created: $Output"
