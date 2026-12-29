# Local Hybrid - shared helpers. Dot-sourced by start/stop/seed/status. Never prints secret values.
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
$script:Here = $PSScriptRoot
$script:Root = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
. (Join-Path $PSScriptRoot "lh.settings.ps1")

$script:StateDir = Join-Path $env:TEMP "local-hybrid"          # outside the repository
$script:StateFile = Join-Path $StateDir "state.json"
$script:SecretFile = Join-Path $StateDir "secrets.json"
$script:Logs = Join-Path $StateDir "logs"
$script:JarDir = Join-Path $StateDir "jars"
$script:WebOrigin = "http://localhost:$($LH.Ports.web)"
# Ports that belong to Dev / other QA stacks: this setup must never use or touch them.
$script:ForbiddenPorts = 5173, 5174, 5436, 5437, 8086, 8087, 8091, 9087, 9091, 9092, 9000, 2181, 29092, 2525, 8080,
                         15436, 15437, 15173, 18087, 18091, 19092, 19000, 58000, 58087, 58091, 58092, 58173, 58436, 58437, 58525

foreach ($k in $LH.Ports.Keys) {
    if ($ForbiddenPorts -contains $LH.Ports[$k] -or $LH.Ports[$k] -lt 58000) { throw "port $k=$($LH.Ports[$k]) collides with a Dev/QA port" }
}
if (-not $LH.TopicPrefix.StartsWith("lh.") -or $LH.TopicPrefix.Length -lt 3) { throw "TopicPrefix must start with 'lh.'" }
foreach ($n in $LH.IdentityDb, $LH.TicketingDb) { if (-not $n.EndsWith("_lh")) { throw "isolated database names must end with _lh" } }

function Initialize-State { New-Item -ItemType Directory -Force $StateDir, $Logs, $JarDir | Out-Null }
function Get-State { if (Test-Path $StateFile) { Get-Content $StateFile -Raw | ConvertFrom-Json } else { $null } }
function Save-State($st) { Initialize-State; $st | ConvertTo-Json -Depth 5 | Set-Content $StateFile -Encoding UTF8 }
function New-Secret([int]$n = 28) { -join ((48..57) + (65..90) + (97..122) | Get-Random -Count $n | ForEach-Object { [char]$_ }) }
function Test-PortFree([int]$port) { -not (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) }

# .env reader (ignored file; values are returned to the caller only, never written to output)
function Get-DotEnv {
    $c = @{}
    $f = Join-Path $Root ".env"
    if (-not (Test-Path $f)) { throw ".env not found in repository root (copy .env.example; never commit it)" }
    foreach ($l in Get-Content $f) { if ($l -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') { $c[$Matches[1]] = $Matches[2].Trim() } }
    $c
}
function Assert-EnvNames($cfg, [string[]]$names) {
    $missing = @($names | Where-Object { -not $cfg.ContainsKey($_) -or -not $cfg[$_] })
    if ($missing.Count) { throw "missing in .env (names only): $($missing -join ', ')" }
}
function Get-Secrets {
    Initialize-State
    if (Test-Path $SecretFile) { return (Get-Content $SecretFile -Raw | ConvertFrom-Json) }
    $key = [Convert]::ToBase64String((1..32 | ForEach-Object { [byte](Get-Random -Maximum 256) }))
    $s = [pscustomobject]@{ identityDb = New-Secret; ticketingDb = New-Secret; authority = New-Secret 40; tokenKey = $key; instance = [guid]::NewGuid().ToString("N").Substring(0, 12) }
    $s | ConvertTo-Json | Set-Content $SecretFile -Encoding UTF8
    $s
}

# ---------------------------------------------------------------- docker (read-only checks + scoped exec)
function Test-ContainerRunning([string]$name) { [bool](docker ps --filter "name=^$name$" --filter "status=running" --format "{{.Names}}") }
function Assert-Infra {
    foreach ($n in $LH.PostgresContainer, $LH.BrokerContainer) { if (-not (Test-ContainerRunning $n)) { throw "container '$n' is not running (this setup REUSES the Dev infrastructure; it never starts or creates containers)" } }
}
# SQL goes through stdin (never argv). superuser over the container's local socket, like the existing QA scripts.
function Invoke-Pg([string]$sql, [string]$db = "postgres") {
    $out = $sql | docker exec -i $LH.PostgresContainer psql -X -U postgres -d $db -v ON_ERROR_STOP=1 -tA 2>&1
    if ($LASTEXITCODE -ne 0) { throw "psql failed on database '$db'" }
    $out
}
# Kafka admin command inside the broker container. The admin password is forwarded BY NAME (docker exec -e NAME) from this process' environment,
# written to a 0600 temp file inside the container for the duration of the command, and removed afterwards. It is never on a command line.
$script:KafkaWrapper = @'
set -u
umask 077
C=$(mktemp)
printf 'security.protocol=SASL_PLAINTEXT\nsasl.mechanism=SCRAM-SHA-512\nsasl.jaas.config=org.apache.kafka.common.security.scram.ScramLoginModule required username="broker-admin" password="%s";\n' "$KAFKA_ADMIN_PASSWORD" > "$C"
tool="$1"; shift
rc=0
"$tool" --bootstrap-server "$LH_BOOT" --command-config "$C" "$@" || rc=$?
rm -f "$C"
exit $rc
'@
function Invoke-Kafka([string[]]$KafkaArgs, [hashtable]$cfg) {
    $env:KAFKA_ADMIN_PASSWORD = $cfg["KAFKA_ADMIN_PASSWORD"]; $env:LH_BOOT = $LH.BrokerInternal
    try {
        $out = ($KafkaWrapper -replace "`r", "") | docker exec -i -e KAFKA_ADMIN_PASSWORD -e LH_BOOT $LH.BrokerContainer sh -s -- @KafkaArgs 2>&1
        if ($LASTEXITCODE -ne 0) { throw "kafka admin command failed: $($KafkaArgs[0])" }
        $out
    } finally { Remove-Item Env:KAFKA_ADMIN_PASSWORD, Env:LH_BOOT -ErrorAction SilentlyContinue }
}
function Get-TopicName([string]$t) { "$($LH.TopicPrefix)$t" }
function Get-TopicEnvName([string]$t) { "KAFKA_TOPIC_" + ($t.ToUpper() -replace '-', '_') }

# ---------------------------------------------------------------- processes
function Add-Process($name, $procId, $expect) {
    $st = Get-State; $list = @($st.processes) + @([pscustomobject]@{ name = $name; pid = $procId; expect = $expect }); $st.processes = $list; Save-State $st
}
function Stop-Recorded([string]$only = "") {
    $st = Get-State; if (-not $st) { return }
    $keep = @()
    foreach ($rec in @($st.processes)) {
        if ($only -and $rec.name -ne $only) { $keep += $rec; continue }
        $p = Get-CimInstance Win32_Process -Filter "ProcessId=$($rec.pid)" -ErrorAction SilentlyContinue
        if ($p -and $p.CommandLine -match $rec.expect) { & taskkill /PID $rec.pid /T /F | Out-Null; Write-Output "stopped $($rec.name) (PID $($rec.pid))" }
        elseif ($p) { Write-Warning "PID $($rec.pid) no longer looks like $($rec.name); NOT stopping it" }
    }
    $st.processes = $keep; Save-State $st
}
function Wait-Http([string]$url, [int]$seconds = 150) {
    for ($i = 0; $i -lt $seconds / 3; $i++) { try { Invoke-WebRequest $url -UseBasicParsing -TimeoutSec 3 | Out-Null; return $true } catch { Start-Sleep 3 } }
    $false
}
function Get-DbComment([string]$kind, [string]$name) {
    if ($kind -eq "database") { Invoke-Pg "SELECT coalesce(shobj_description(oid,'pg_database'),'-') FROM pg_database WHERE datname='$name'" }
    else { Invoke-Pg "SELECT coalesce(shobj_description(oid,'pg_authid'),'-') FROM pg_roles WHERE rolname='$name'" }
}
