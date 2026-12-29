<#
 Disposable, isolated Identity instance for destructive QA (last-ADMIN, throttle, token races).
 It uses its OWN temporary database (identity_qa_iso) inside the existing identity PostgreSQL container and
 its own port (8097); the main dev database and the 120 seeded accounts are never touched.
 Usage: .\scripts\qa-isolated-identity.ps1 -Action up|down
 'down' stops only the process listening on 8097 and drops identity_qa_iso. Local development only.
#>
param([Parameter(Mandatory)][ValidateSet("up","down")][string]$Action)
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$logs = Join-Path $root ".local\runtime"; New-Item -ItemType Directory -Force $logs | Out-Null
$container = "postgres-identity-service"; $db = "identity_qa_iso"; $port = 8097
$cfg = @{}
foreach ($line in Get-Content (Join-Path $root ".env")) { if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') { $cfg[$Matches[1]] = $Matches[2].Trim() } }
function Need($k) { if (-not $cfg[$k]) { throw "$k missing in .env" }; $cfg[$k] }

# Safety: only a disposable identity_qa_* database may ever be created or dropped, never the real one.
if ($db -notmatch '^identity_qa_[a-z]+$' -or $db -eq 'identity_service') { throw "refusing to operate on database '$db'" }
if ($port -eq 8087 -or $port -eq 8091) { throw "refusing to use dev port $port" }

function Stop-Iso {
    $c = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue
    foreach ($conn in $c) {
        # Kill the listener tree only when it really is this repository's Identity instance.
        $proc = Get-CimInstance Win32_Process -Filter "ProcessId=$($conn.OwningProcess)"
        $parent = if ($proc) { Get-CimInstance Win32_Process -Filter "ProcessId=$($proc.ParentProcessId)" } else { $null }
        $text = "$($proc.CommandLine) $($parent.CommandLine)"
        if ($text -match 'identity-service|IdentityServiceApplication|spring-boot:run') { & taskkill /PID $conn.OwningProcess /T /F | Out-Null }
        else { Write-Warning "port $port is held by an unrelated process (PID $($conn.OwningProcess)); not stopping it" }
    }
}
if ($Action -eq "down") {
    Stop-Iso
    docker exec $container psql -U postgres -d postgres -c "DROP DATABASE IF EXISTS $db WITH (FORCE)" | Out-Null   # $db is a validated constant
    Write-Output "isolated identity stopped and $db dropped"; return
}
$exists = docker exec $container psql -U postgres -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='$db'"
if (-not $exists) {
    # Same owner as the real identity database, so the application's own DB user can run the Flyway migrations.
    $owner = (docker exec $container psql -U postgres -d postgres -tAc "SELECT pg_get_userbyid(datdba) FROM pg_database WHERE datname='identity_service'").Trim()
    docker exec $container psql -U postgres -d postgres -c "CREATE DATABASE $db OWNER $owner" | Out-Null
}
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5436/$db"
$env:SPRING_DATASOURCE_PASSWORD = Need "IDENTITY_DB_PASSWORD"
$env:SECURITY_INTERNAL_AUTHORITY_SHARED_SECRET = Need "INTERNAL_AUTHORITY_SHARED_SECRET"
$env:SPRING_FLYWAY_LOCATIONS = "classpath:db/migration"          # no dev-seed admin
$env:SPRING_KAFKA_BOOTSTRAP_SERVERS = "localhost:9092"
$env:SERVER_PORT = "$port"
$env:SECURITY_JWT_PRIVATE_KEY_PATH = (Join-Path $logs "iso-private_key.pem")
$env:SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS = "5"                 # the real default, so 429 is reachable
$env:SECURITY_RATE_LIMIT_AUTH_WINDOW_SECONDS = "8"               # short window to observe recovery
Start-Process -FilePath "cmd.exe" -ArgumentList @("/c", ".\mvnw.cmd -B -ntp -q spring-boot:run") -WorkingDirectory (Join-Path $root "backend\identity-service") -WindowStyle Hidden `
    -RedirectStandardOutput (Join-Path $logs "identity-iso.log") -RedirectStandardError (Join-Path $logs "identity-iso.err.log") | Out-Null
Write-Output "started isolated identity on :$port (db $db)"
