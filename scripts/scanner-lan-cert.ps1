<#
 BATCH-07 phone demo, step 1 (opt-in): create a LOCAL development CA and a server certificate for the LAN IP of this PC.
 Everything is written OUTSIDE the repository (default %USERPROFILE%\.gate-keep-dev-tls). Private keys never enter Git.
 Usage:  powershell -NoProfile -ExecutionPolicy Bypass -File scripts\scanner-lan-cert.ps1 -LanIp 192.168.0.105
 Then install  <OutDir>\gate-keep-dev-ca.crt  (public certificate only) on the phone and trust it (see the Vietnamese guide).
#>
param(
    [Parameter(Mandatory = $true)][string]$LanIp,
    [string]$OutDir = (Join-Path $env:USERPROFILE ".gate-keep-dev-tls"),
    [int]$Days = 14
)
$ErrorActionPreference = "Stop"
function Run-OpenSsl { $prev = $ErrorActionPreference; $ErrorActionPreference = "Continue"; & $openssl @args 2>&1 | Out-Null; $code = $LASTEXITCODE; $ErrorActionPreference = $prev; if ($code -ne 0) { throw "openssl failed ($code)" } }
if ($LanIp -notmatch '^\d{1,3}(\.\d{1,3}){3}$') { throw "LanIp must be an IPv4 address" }
$openssl = (Get-Command openssl -ErrorAction SilentlyContinue).Source
if (-not $openssl) { $openssl = "C:\Program Files\Git\usr\bin\openssl.exe" }
if (-not (Test-Path $openssl)) { throw "openssl not found (Git for Windows ships one)" }
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
if ((Resolve-Path -LiteralPath (New-Item -ItemType Directory -Force $OutDir)).Path.StartsWith($repo)) { throw "OutDir must be outside the repository" }
$ca = Join-Path $OutDir "gate-keep-dev-ca"; $srv = Join-Path $OutDir "scanner-server"
if (-not (Test-Path "$ca.key")) {
    Run-OpenSsl req -x509 -newkey rsa:3072 -nodes -keyout "$ca.key" -out "$ca.crt" -days $Days -subj "/CN=Gate-Keep local development CA (demo only)" -addext "basicConstraints=critical,CA:TRUE,pathlen:0" -addext "keyUsage=critical,keyCertSign,cRLSign"
}
$ext = Join-Path $OutDir "san.ext"
@"
basicConstraints=CA:FALSE
keyUsage=digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=IP:$LanIp,DNS:localhost,IP:127.0.0.1
"@ | Set-Content -Encoding ascii $ext
Run-OpenSsl req -newkey rsa:2048 -nodes -keyout "$srv.key" -out "$srv.csr" -subj "/CN=$LanIp"
Run-OpenSsl x509 -req -in "$srv.csr" -CA "$ca.crt" -CAkey "$ca.key" -CAcreateserial -out "$srv.crt" -days $Days -extfile $ext
Remove-Item "$srv.csr", $ext -ErrorAction SilentlyContinue
Write-Output "CA certificate (install on the phone): $ca.crt"
Write-Output "Server cert/key (used by scanner-lan-start.ps1, keep private): $srv.crt / $srv.key"
Write-Output "Valid for $Days days; SAN includes $LanIp. The CA private key stays in $OutDir - delete the folder after the demo."
