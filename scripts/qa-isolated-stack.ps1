<#
 Ephemeral, ISOLATED QA stack for the live Playwright regressions (BATCH-02/03/04/05). Local development only.

 What it creates (every Docker object carries the label com.ticketing.qa=b05 and the name prefix qa-b05-):
   network  qa-b05-net
   qa-b05-pg-identity   PostgreSQL 16  127.0.0.1:15436   (copy of the identity dataset, restored from a read-only pg_dump)
   qa-b05-pg-ticketing  PostgreSQL 16  127.0.0.1:15437   (restored from the pre-V17 backup file; Flyway then applies V17)
   qa-b05-zookeeper / qa-b05-broker   Kafka 19092  (own broker: its topics, consumer groups and outbox traffic never touch the main one)
   qa-b05-object-storage RustFS 127.0.0.1:19000 (own bucket namespace and QA-only application keys)
 Host processes (PIDs recorded in the state file): mail sink 12525, Identity 18087, Ticketing 18091, Vite web 15173.

 Isolation guarantees: no QA process is given a main-stack port (5436 5437 9092 9000 8087 8091 5173 2525); payments are MOCK only
 (VNPay disabled, no merchant credentials passed); QA-only random secrets live in %TEMP%\qa-b05 (outside the repository).
 'down' removes only the labelled containers/network and stops only the recorded PIDs. It never prunes Docker, never touches volumes
 of the main stack and never touches TechRadar or any other container.

 Usage: .\scripts\qa-isolated-stack.ps1 -Action up|status|down
#>
param([Parameter(Mandatory)][ValidateSet("up", "status", "down")][string]$Action,
      [string]$TicketingBackup = "C:\Users\Admin\db-backups\ticketing-b05-pre-v17\ticketing_platform_pre_v17_final.dump")
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$stateDir = Join-Path $env:TEMP "qa-b05"; New-Item -ItemType Directory -Force $stateDir | Out-Null
$stateFile = Join-Path $stateDir "state.json"
$logs = Join-Path $stateDir "logs"; New-Item -ItemType Directory -Force $logs | Out-Null
$P = @{ pgIdentity = 15436; pgTicketing = 15437; kafka = 19092; storage = 19000; identity = 18087; ticketing = 18091; mail = 12525; web = 15173 }
$MainPorts = 5436, 5437, 9092, 9000, 8087, 8091, 5173, 2525, 2181, 29092
foreach ($k in $P.Keys) { if ($MainPorts -contains $P[$k]) { throw "QA port for $k collides with a main-stack port" } }
$label = "com.ticketing.qa=b05"; $net = "qa-b05-net"
$containers = "qa-b05-pg-identity", "qa-b05-pg-ticketing", "qa-b05-zookeeper", "qa-b05-broker", "qa-b05-object-storage"

function Get-Cfg { $c = @{}; foreach ($l in Get-Content (Join-Path $root ".env")) { if ($l -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') { $c[$Matches[1]] = $Matches[2].Trim() } }; $c }
function New-Secret([int]$n = 24) { -join ((48..57) + (65..90) + (97..122) | Get-Random -Count $n | ForEach-Object { [char]$_ }) }
function Test-PortFree([int]$port) { -not (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) }
function Stop-RecordedProcess($rec) {
    $p = Get-CimInstance Win32_Process -Filter "ProcessId=$($rec.pid)" -ErrorAction SilentlyContinue
    if ($p -and $p.CommandLine -match $rec.expect) { & taskkill /PID $rec.pid /T /F | Out-Null; Write-Output "stopped $($rec.name) (PID $($rec.pid))" }
    elseif ($p) { Write-Warning "PID $($rec.pid) no longer looks like $($rec.name); not stopping it" }
}

if ($Action -eq "status") {
    docker ps -a --filter "label=$label" --format "{{.Names}}  {{.Status}}  {{.Ports}}"
    if (Test-Path $stateFile) { (Get-Content $stateFile | ConvertFrom-Json).processes | ForEach-Object { "{0} PID {1} alive={2}" -f $_.name, $_.pid, [bool](Get-Process -Id $_.pid -ErrorAction SilentlyContinue) } }
    return
}

if ($Action -eq "down") {
    if (Test-Path $stateFile) { foreach ($rec in (Get-Content $stateFile | ConvertFrom-Json).processes) { Stop-RecordedProcess $rec } }
    foreach ($c in $containers) {
        $has = docker ps -a --filter "name=^$c$" --filter "label=$label" --format "{{.Names}}"
        if ($has) { docker rm -f $c | Out-Null; Write-Output "removed $c" }
    }
    if (docker network ls --filter "name=^$net$" --filter "label=$label" --format "{{.Name}}") { docker network rm $net | Out-Null; Write-Output "removed network $net" }
    if (Test-Path $stateFile) { Remove-Item $stateFile -Force }
    return
}

# ------------------------------------------------------------------ up
if (Test-Path $stateFile) { throw "QA stack state exists; run -Action down first" }
foreach ($k in $P.Keys) { if (-not (Test-PortFree $P[$k])) { throw "QA port $($P[$k]) ($k) is already in use" } }
if (-not (Test-Path $TicketingBackup)) { throw "ticketing backup not found: $TicketingBackup" }
$cfg = Get-Cfg
$s = @{ pgSuper = New-Secret; identityDb = New-Secret; ticketingDb = New-Secret; authority = New-Secret 40; storageRoot = New-Secret 32; storageAppKey = "qaapp" + (New-Secret 8); storageAppSecret = New-Secret 32 }
$state = @{ processes = @() }
$state | ConvertTo-Json -Depth 4 | Set-Content $stateFile   # written early so 'down' can clean up a half-built stack

docker network create --label $label $net | Out-Null
docker run -d --name qa-b05-zookeeper --label $label --network $net --memory 256m -e ZOOKEEPER_CLIENT_PORT=2181 -e KAFKA_HEAP_OPTS="-Xmx160m -Xms64m" confluentinc/cp-zookeeper:7.5.0 | Out-Null
docker run -d --name qa-b05-broker --label $label --network $net --memory 768m -p 127.0.0.1:$($P.kafka):9092 `
    -e KAFKA_BROKER_ID=1 -e KAFKA_ZOOKEEPER_CONNECT=qa-b05-zookeeper:2181 -e KAFKA_HEAP_OPTS="-Xmx384m -Xms192m" `
    -e KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=PLAINTEXT:PLAINTEXT,PLAINTEXT_HOST:PLAINTEXT -e KAFKA_LISTENERS=PLAINTEXT://0.0.0.0:29092,PLAINTEXT_HOST://0.0.0.0:9092 `
    -e KAFKA_ADVERTISED_LISTENERS=PLAINTEXT://qa-b05-broker:29092,PLAINTEXT_HOST://localhost:$($P.kafka) -e KAFKA_INTER_BROKER_LISTENER_NAME=PLAINTEXT `
    -e KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR=1 -e KAFKA_AUTO_CREATE_TOPICS_ENABLE=true confluentinc/cp-kafka:7.5.0 | Out-Null
docker run -d --name qa-b05-pg-identity --label $label --network $net --memory 256m -p 127.0.0.1:$($P.pgIdentity):5432 -e POSTGRES_PASSWORD=$($s.pgSuper) postgres:16-alpine | Out-Null
docker run -d --name qa-b05-pg-ticketing --label $label --network $net --memory 256m -p 127.0.0.1:$($P.pgTicketing):5432 -e POSTGRES_PASSWORD=$($s.pgSuper) postgres:16-alpine | Out-Null
docker run -d --name qa-b05-object-storage --label $label --network $net --memory 256m -p 127.0.0.1:$($P.storage):9000 `
    -e RUSTFS_ACCESS_KEY=$($s.storageAppKey)root -e RUSTFS_SECRET_KEY=$($s.storageRoot) -e RUSTFS_ADDRESS=":9000" -e RUSTFS_CONSOLE_ENABLE=false -e RUSTFS_OBS_LOGGER_LEVEL=error `
    rustfs/rustfs@sha256:69bd3c4d8d79b74723bfd68c9fbd9085155d4d4b44a5a136d87502f3075cc68c | Out-Null

foreach ($pg in "qa-b05-pg-identity", "qa-b05-pg-ticketing") {
    for ($i = 0; $i -lt 40; $i++) { docker exec $pg pg_isready -U postgres 2>$null | Out-Null; if ($LASTEXITCODE -eq 0) { break }; Start-Sleep 2 }
}
# roles + databases (owned by the application roles, like the real topology)
docker exec qa-b05-pg-identity psql -U postgres -c "CREATE ROLE identity_app LOGIN PASSWORD '$($s.identityDb)'" -c "CREATE DATABASE identity_service OWNER identity_app" | Out-Null
docker exec qa-b05-pg-ticketing psql -U postgres -c "CREATE ROLE ticketing_app LOGIN PASSWORD '$($s.ticketingDb)'" -c "CREATE DATABASE ticketing_platform OWNER ticketing_app" | Out-Null

# identity data: one read-only dump of the main identity database (accounts only; nothing is written to the main database)
docker exec postgres-identity-service sh -c "pg_dump -U postgres -d identity_service -Fc --no-owner --no-acl -f /tmp/qa_b05_identity.dump"
$idDump = Join-Path $stateDir "identity.dump"
docker cp postgres-identity-service:/tmp/qa_b05_identity.dump $idDump
docker exec postgres-identity-service rm -f /tmp/qa_b05_identity.dump
docker cp $idDump qa-b05-pg-identity:/tmp/identity.dump
docker exec -e PGPASSWORD=$($s.identityDb) qa-b05-pg-identity pg_restore -U identity_app -h 127.0.0.1 -d identity_service --no-owner --no-acl /tmp/identity.dump
Remove-Item $idDump -Force
# ticketing data: the pre-V17 backup FILE (the main ticketing database is not contacted); Flyway applies V17 on first start
docker cp $TicketingBackup qa-b05-pg-ticketing:/tmp/ticketing.dump
docker exec -e PGPASSWORD=$($s.ticketingDb) qa-b05-pg-ticketing pg_restore -U ticketing_app -h 127.0.0.1 -d ticketing_platform --no-owner --no-acl /tmp/ticketing.dump

# object storage: QA-only application keys, provisioned with the repository script against the QA container
$envFile = Join-Path $stateDir "qa-storage.env"
"OBJECT_STORAGE_APP_ACCESS_KEY=$($s.storageAppKey)`nOBJECT_STORAGE_APP_SECRET_KEY=$($s.storageAppSecret)" | Set-Content $envFile
for ($i = 0; $i -lt 30; $i++) { try { Invoke-WebRequest "http://127.0.0.1:$($P.storage)/health" -UseBasicParsing -TimeoutSec 2 | Out-Null; break } catch { Start-Sleep 2 } }
& (Join-Path $root "scripts\object-storage\provision.ps1") -Container qa-b05-object-storage -EnvFile $envFile | Out-Null

# effective-configuration guard BEFORE any application process starts
$idUrl = "jdbc:postgresql://localhost:$($P.pgIdentity)/identity_service"; $tkUrl = "jdbc:postgresql://localhost:$($P.pgTicketing)/ticketing_platform"
foreach ($u in $idUrl, $tkUrl) { if ($u -match ':(5436|5437)/') { throw "refusing: QA datasource points at a main database" } }
Write-Output "QA datasources: $idUrl | $tkUrl ; kafka localhost:$($P.kafka) ; storage localhost:$($P.storage) (no secrets printed)"

function Start-QA($name, $expect, $workDir, $file, $argList, $envMap) {
    foreach ($k in $envMap.Keys) { [Environment]::SetEnvironmentVariable($k, $envMap[$k], "Process") }
    $proc = Start-Process -FilePath $file -ArgumentList $argList -WorkingDirectory $workDir -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $logs "$name.log") -RedirectStandardError (Join-Path $logs "$name.err.log")
    $script:state.processes += @{ name = $name; pid = $proc.Id; expect = $expect }
    $script:state | ConvertTo-Json -Depth 4 | Set-Content $stateFile
    Write-Output "started $name (PID $($proc.Id), log $logs\$name.log)"
}
$webOrigin = "http://localhost:$($P.web)"
$mail = @{ MAIL_HOST = "127.0.0.1"; MAIL_PORT = "$($P.mail)"; MAIL_USERNAME = ""; MAIL_PASSWORD = ""; MAIL_SMTP_AUTH = "false"; MAIL_STARTTLS = "false"; MAIL_FROM = "no-reply@qa.local" }
# nothing from the main payment/merchant configuration may leak into the QA processes
$noVnpay = @{ VNPAY_TMN_CODE = ""; VNPAY_HASH_SECRET = ""; VNPAY_RETURN_URL = ""; TICKETING_PAYMENT_PROVIDER = "mock"; TICKETING_PAYMENT_VNPAY_ENABLED = "false"
              TICKETING_PAYMENT_VNPAY_INITIATION_ENABLED = "false"; TICKETING_PAYMENT_VNPAY_RECOVERY_ENABLED = "false"; TICKETING_PAYMENT_MOCK_ENABLED = "true"
              TICKETING_PAYMENT_MOCK_CUSTOMER_CHECKOUT_ENABLED = "true"; TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME = "true" }

Start-QA "mail" "dev-mail-capture" $root "node" @("backend/ticketing-platform/scripts/dev-mail-capture.mjs", "$($P.mail)") @{}
Start-QA "identity" "mvnw|spring-boot|identity" (Join-Path $root "backend\identity-service") "cmd.exe" @("/c", ".\mvnw.cmd -B -ntp -q spring-boot:run `"-Dspring-boot.run.jvmArguments=-Xmx320m`"") (@{
        SPRING_DATASOURCE_URL = $idUrl; SPRING_DATASOURCE_PASSWORD = $s.identityDb; SERVER_PORT = "$($P.identity)"
        SECURITY_INTERNAL_AUTHORITY_SHARED_SECRET = $s.authority; SPRING_FLYWAY_LOCATIONS = $cfg["IDENTITY_SERVICE_FLYWAY_LOCATIONS"]
        SPRING_KAFKA_BOOTSTRAP_SERVERS = "localhost:$($P.kafka)"; SECURITY_JWT_PRIVATE_KEY_PATH = (Join-Path $stateDir "identity_private_key.pem")
        SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS = "200"; CORS_ALLOWED_ORIGINS = $webOrigin; FRONTEND_BASE_URL = $webOrigin } + $mail)
Start-QA "ticketing" "mvnw|spring-boot|ticketing" (Join-Path $root "backend\ticketing-platform") "cmd.exe" @("/c", ".\mvnw.cmd -B -ntp -q spring-boot:run `"-Dspring-boot.run.jvmArguments=-Xmx448m`"") (@{
        SPRING_DATASOURCE_URL = $tkUrl; SPRING_DATASOURCE_PASSWORD = $s.ticketingDb; SERVER_PORT = "$($P.ticketing)"
        SECURITY_INTERNAL_AUTHORITY_SHARED_SECRET = $s.authority; SPRING_KAFKA_BOOTSTRAP_SERVERS = "localhost:$($P.kafka)"
        SECURITY_JWT_JWK_SET_URI = "http://localhost:$($P.identity)/.well-known/jwks.json"; SECURITY_CURRENT_AUTHORITY_BASE_URL = "http://localhost:$($P.identity)"
        CORS_ALLOWED_ORIGINS = $webOrigin; FRONTEND_BASE_URL = $webOrigin; TICKETING_REQUIRE_VERIFIED_EMAIL = "true"
        TICKETING_QR_PRIVATE_KEY_PATH = (Join-Path $stateDir "ticket_signing_key.pem"); TICKETING_QR_REQUIRE_EXISTING_KEY = "false"
        OBJECT_STORAGE_ENDPOINT = "http://localhost:$($P.storage)"; OBJECT_STORAGE_APP_ACCESS_KEY = $s.storageAppKey; OBJECT_STORAGE_APP_SECRET_KEY = $s.storageAppSecret
        SPRING_FLYWAY_LOCATIONS = "classpath:db/migration"; SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS = "200" } + $mail + $noVnpay)
Start-QA "web" "vite" (Join-Path $root "frontend") "cmd.exe" @("/c", "npm run dev -- --host localhost --port $($P.web) --strictPort") @{
        VITE_USER_SERVICE_URL = "http://localhost:$($P.identity)"; VITE_TICKETING_SERVICE_URL = "http://localhost:$($P.ticketing)" }
Write-Output "QA stack starting. Identity http://localhost:$($P.identity)  Ticketing http://localhost:$($P.ticketing)  Web $webOrigin  (state: $stateFile)"
