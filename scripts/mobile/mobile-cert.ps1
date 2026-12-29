<#
 Mobile check-in: make sure a valid LAN certificate exists, reusing the BATCH-07 CA and script (scripts\scanner-lan-cert.ps1).
 Reuses the existing CA + server certificate when ALL hold: files exist, both valid for at least -MinDaysLeft more days, the server
 certificate's SAN contains the current LAN IP, and it verifies against the CA. Otherwise (re)issues the server certificate.
 It never touches the Windows trust store, never prints a private key, and refuses a TlsDir inside the repository.
 Output: one line "MOBILE_TLS_DIR=<dir>" and "MOBILE_LAN_IP=<ip>" for callers. Usage:
   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\mobile\mobile-cert.ps1 [-LanIp 192.168.0.105] [-CheckOnly]
#>
param(
    [string]$LanIp,
    [string]$TlsDir = (Join-Path $env:USERPROFILE ".gate-keep-dev-tls"),
    [int]$MinDaysLeft = 3,
    [switch]$CheckOnly
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
if ($TlsDir.StartsWith($repo)) { throw "TlsDir must be outside the repository" }
$openssl = (Get-Command openssl -ErrorAction SilentlyContinue).Source
if (-not $openssl) { $openssl = "C:\Program Files\Git\usr\bin\openssl.exe" }
if (-not (Test-Path $openssl)) { throw "openssl not found (Git for Windows ships one)" }

function Get-LanIp {
    # Interface of the default route; skips virtual adapters (VMware, WSL, Hyper-V, Docker).
    $route = Get-NetRoute -DestinationPrefix "0.0.0.0/0" | Sort-Object RouteMetric | Where-Object { (Get-NetAdapter -InterfaceIndex $_.InterfaceIndex -ErrorAction SilentlyContinue).InterfaceDescription -notmatch 'VMware|Hyper-V|Virtual|WSL|Docker|Tailscale|VPN' } | Select-Object -First 1
    if (-not $route) { throw "No physical default-route interface found; pass -LanIp." }
    (Get-NetIPAddress -InterfaceIndex $route.InterfaceIndex -AddressFamily IPv4 | Where-Object { $_.PrefixOrigin -ne 'WellKnown' } | Select-Object -First 1).IPAddress
}
if (-not $LanIp) { $LanIp = Get-LanIp }
if ($LanIp -notmatch '^\d{1,3}(\.\d{1,3}){3}$') { throw "LanIp must be an IPv4 address" }

function Test-Expiry($file) {
    $text = & $openssl x509 -in $file -noout -enddate 2>$null
    if ($LASTEXITCODE -ne 0 -or -not $text) { return -1 }
    $end = [datetime]::ParseExact(($text -replace '^notAfter=', '').Trim(), 'MMM d HH:mm:ss yyyy GMT', [Globalization.CultureInfo]::InvariantCulture, 'AssumeUniversal,AdjustToUniversal')
    [math]::Floor(($end - [datetime]::UtcNow).TotalDays)
}
function Test-Reusable {
    $ca = Join-Path $TlsDir "gate-keep-dev-ca.crt"; $srv = Join-Path $TlsDir "scanner-server.crt"; $key = Join-Path $TlsDir "scanner-server.key"
    if (-not ((Test-Path $ca) -and (Test-Path $srv) -and (Test-Path $key))) { return "missing files" }
    $caDays = Test-Expiry $ca; $srvDays = Test-Expiry $srv
    if ($caDays -lt $MinDaysLeft) { return "CA expires in $caDays day(s)" }
    if ($srvDays -lt $MinDaysLeft) { return "server certificate expires in $srvDays day(s)" }
    if (-not ((& $openssl x509 -in $srv -noout -ext subjectAltName 2>$null) -match "IP Address:$([regex]::Escape($LanIp))(,|\s|$)")) { return "SAN does not contain $LanIp" }
    & $openssl verify -CAfile $ca $srv 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { return "server certificate does not verify against the CA" }
    return $null
}
$why = Test-Reusable
if (-not $why) { Write-Output "REUSE: CA and server certificate are valid for $LanIp (CA $(Test-Expiry (Join-Path $TlsDir 'gate-keep-dev-ca.crt')) d, server $(Test-Expiry (Join-Path $TlsDir 'scanner-server.crt')) d left)." }
elseif ($CheckOnly) { Write-Output "REISSUE NEEDED: $why"; exit 3 }
else {
    Write-Output "REISSUE: $why"
    $caFile = Join-Path $TlsDir "gate-keep-dev-ca.crt"
    if ((Test-Path $caFile) -and (Test-Expiry $caFile) -lt $MinDaysLeft) { throw "The CA itself is (nearly) expired. Delete $TlsDir after removing the old CA from phones, then rerun (new CA must be installed on phones again)." }
    & (Join-Path $repo "scripts\scanner-lan-cert.ps1") -LanIp $LanIp -OutDir $TlsDir | Out-Null
    $why = Test-Reusable; if ($why) { throw "Certificate still not usable after reissue: $why" }
}
$fp = (& $openssl x509 -in (Join-Path $TlsDir "gate-keep-dev-ca.crt") -noout -fingerprint -sha256) -replace '^.*Fingerprint=', ''
Write-Output "CA file for phones (public certificate only): $(Join-Path $TlsDir 'gate-keep-dev-ca.crt')"
Write-Output "CA SHA-256 fingerprint (compare on the phone before trusting): $fp"
Write-Output "MOBILE_TLS_DIR=$TlsDir"
Write-Output "MOBILE_LAN_IP=$LanIp"
