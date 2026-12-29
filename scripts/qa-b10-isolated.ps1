<#
 BATCH-10 ISOLATED QA stack (local-first, no image rebuilds). Local development only.

   .\scripts\qa-b10-isolated.ps1 -Action up|status|down
   .\scripts\qa-b10-isolated.ps1 -Action stop-ticketing | start-ticketing [-MailPort <n>] [-LeaseSeconds <n>] | stop-identity | start-identity
   .\scripts\qa-b10-isolated.ps1 -Action old-identity-up | old-identity-down     (the Development identity IMAGE, to prove the Ticketing-first rollout)

 Containers (label com.ticketing.qa=b10, prefix qa-b10-): network qa-b10-net, PostgreSQL 58436 (identity) and 58437 (ticketing),
 Kafka 58092 (own broker/zookeeper), RustFS 58000. Host processes (PIDs in the state file): mail sink 58525, Identity 58087,
 Ticketing 58091 - both started with `java -jar` from the jars built from source (`mvnw -pl ticketing-platform,identity-service -am package`).

 Data: ONE read-only pg_dump of each Development database (identity_service, ticketing_platform) is restored into the QA databases, so
 Flyway V27/V28 run against a copy of real Development data. Nothing is ever written to the main stack.

 Mail: MAIL_MODE=CAPTURE with the local sink (127.0.0.1). The QA processes are never given a Resend credential, so no real e-mail can be
 sent from here, including from the historical outbox backlog that this copy contains.

 Isolation: no QA process or container uses a main-stack port (5173 5174 5436 5437 8086 8087 8091 9092 9000 2181 29092 2525).
 'down' removes only the labelled objects and stops only the recorded PIDs. It never prunes Docker and never touches volumes.
 Secrets are random, live in %TEMP%\qa-b10 (outside the repository) and are never printed.
#>
param([Parameter(Mandatory)][ValidateSet("up", "status", "down", "stop-ticketing", "start-ticketing", "stop-identity", "start-identity", "old-identity-up", "old-identity-down", "refresh-jars")][string]$Action,
      [int]$MailPort = 0, [int]$LeaseSeconds = 120, [string]$DevPostgres = "postgres")
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$stateDir = Join-Path $env:TEMP "qa-b10"; New-Item -ItemType Directory -Force $stateDir | Out-Null
$stateFile = Join-Path $stateDir "state.json"; $secretFile = Join-Path $stateDir "secrets.json"
$logs = Join-Path $stateDir "logs"; New-Item -ItemType Directory -Force $logs | Out-Null
$P = @{ pgIdentity = 58436; pgTicketing = 58437; kafka = 58092; storage = 58000; identity = 58087; ticketing = 58091; mail = 58525; web = 58173 }
$MainPorts = 5173, 5174, 5436, 5437, 8086, 8087, 8091, 9092, 9000, 2181, 29092, 2525
foreach ($k in $P.Keys) { if ($MainPorts -contains $P[$k]) { throw "QA port for $k collides with a main-stack port" } }
$label = "com.ticketing.qa=b10"; $net = "qa-b10-net"
$containers = "qa-b10-pg-identity", "qa-b10-pg-ticketing", "qa-b10-zookeeper", "qa-b10-broker", "qa-b10-object-storage", "qa-b10-identity-old"
$jarSrc = @{ identity = Join-Path $root "backend\identity-service\target\identity-service-0.0.1-SNAPSHOT.jar"; ticketing = Join-Path $root "backend\ticketing-platform\target\ticketing-platform-0.0.1-SNAPSHOT.jar" }
# the QA processes run from COPIES of the jars (a later `mvn test` in the same module rewrites target/ and would break a restart)
$jarDir = Join-Path $stateDir "jars"; $jar = @{ identity = Join-Path $jarDir "identity.jar"; ticketing = Join-Path $jarDir "ticketing.jar" }
function Update-Jars { New-Item -ItemType Directory -Force $jarDir | Out-Null; foreach ($k in $jarSrc.Keys) { if (-not (Test-Path $jarSrc[$k])) { throw "jar missing: $($jarSrc[$k]) (run: mvnw -pl ticketing-platform,identity-service -am package -DskipTests)" }; Copy-Item $jarSrc[$k] $jar[$k] -Force } }

function New-Secret([int]$n = 24) { -join ((48..57) + (65..90) + (97..122) | Get-Random -Count $n | ForEach-Object { [char]$_ }) }
function Test-PortFree([int]$port) { -not (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) }
function Get-State { if (Test-Path $stateFile) { Get-Content $stateFile -Raw | ConvertFrom-Json } else { [pscustomobject]@{ processes = @() } } }
function Save-State($st) { $st | ConvertTo-Json -Depth 4 | Set-Content $stateFile }
function Stop-Recorded([string]$name) {
    $st = Get-State; $keep = @()
    foreach ($rec in @($st.processes)) {
        if ($rec.name -ne $name) { $keep += $rec; continue }
        $p = Get-CimInstance Win32_Process -Filter "ProcessId=$($rec.pid)" -ErrorAction SilentlyContinue
        if ($p -and $p.CommandLine -match $rec.expect) { & taskkill /PID $rec.pid /T /F | Out-Null; Write-Output "stopped $($rec.name) (PID $($rec.pid))" }
        elseif ($p) { Write-Warning "PID $($rec.pid) no longer looks like $($rec.name); not stopping it" }
    }
    $st.processes = $keep; Save-State $st
}
function Start-QA($name, $expect, $workDir, $file, $argList, $envMap) {
    foreach ($k in $envMap.Keys) { [Environment]::SetEnvironmentVariable($k, $envMap[$k], "Process") }
    $proc = Start-Process -FilePath $file -ArgumentList $argList -WorkingDirectory $workDir -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $logs "$name.log") -RedirectStandardError (Join-Path $logs "$name.err.log")
    $st = Get-State; $st.processes = @($st.processes) + @([pscustomobject]@{ name = $name; pid = $proc.Id; expect = $expect }); Save-State $st
    Write-Output "started $name (PID $($proc.Id), log $logs\$name.log)"
}
function Get-Secrets { Get-Content $secretFile -Raw | ConvertFrom-Json }
function Get-ProcEnv {
    $s = Get-Secrets; $webOrigin = "http://localhost:$($P.web)"
    $port = if ($MailPort -gt 0) { $MailPort } else { $P.mail }
    $mail = @{ MAIL_MODE = "CAPTURE"; MAIL_HOST = "127.0.0.1"; MAIL_PORT = "$port"; MAIL_USERNAME = ""; MAIL_PASSWORD = ""; MAIL_SMTP_AUTH = "false"; MAIL_STARTTLS = "false"
               MAIL_STARTTLS_REQUIRED = "false"; MAIL_FROM = "no-reply@qa.local"; MAIL_ALLOW_ANY_RECIPIENT = "false"; NOTIFICATION_TOKEN_KEY = $s.tokenKey; NOTIFICATION_TOKEN_KEY_ID = "k1" }
    $noVnpay = @{ VNPAY_TMN_CODE = ""; VNPAY_HASH_SECRET = ""; VNPAY_RETURN_URL = ""; TICKETING_PAYMENT_PROVIDER = "mock"; TICKETING_PAYMENT_VNPAY_ENABLED = "false"
                  TICKETING_PAYMENT_VNPAY_INITIATION_ENABLED = "false"; TICKETING_PAYMENT_VNPAY_RECOVERY_ENABLED = "false"; TICKETING_PAYMENT_MOCK_ENABLED = "true"
                  TICKETING_PAYMENT_MOCK_CUSTOMER_CHECKOUT_ENABLED = "true"; TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME = "true" }
    $idUrl = "jdbc:postgresql://localhost:$($P.pgIdentity)/identity_service"; $tkUrl = "jdbc:postgresql://localhost:$($P.pgTicketing)/ticketing_platform"
    foreach ($u in $idUrl, $tkUrl) { if ($u -match ':(5436|5437)/') { throw "refusing: QA datasource points at a main database" } }
    @{ identity = (@{ SPRING_DATASOURCE_URL = $idUrl; SPRING_DATASOURCE_PASSWORD = $s.identityDb; SERVER_PORT = "$($P.identity)"
            SECURITY_INTERNAL_AUTHORITY_SHARED_SECRET = $s.authority; SPRING_FLYWAY_LOCATIONS = "classpath:db/migration,classpath:db/dev-seed"
            SPRING_KAFKA_BOOTSTRAP_SERVERS = "localhost:$($P.kafka)"; SECURITY_JWT_PRIVATE_KEY_PATH = (Join-Path $stateDir "identity_private_key.pem")
            SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS = "500"; CORS_ALLOWED_ORIGINS = $webOrigin; FRONTEND_BASE_URL = $webOrigin } + $mail)
       ticketing = (@{ SPRING_DATASOURCE_URL = $tkUrl; SPRING_DATASOURCE_PASSWORD = $s.ticketingDb; SERVER_PORT = "$($P.ticketing)"
            SECURITY_INTERNAL_AUTHORITY_SHARED_SECRET = $s.authority; SPRING_KAFKA_BOOTSTRAP_SERVERS = "localhost:$($P.kafka)"
            SECURITY_JWT_JWK_SET_URI = "http://localhost:$($P.identity)/.well-known/jwks.json"; SECURITY_CURRENT_AUTHORITY_BASE_URL = "http://localhost:$($P.identity)"
            CORS_ALLOWED_ORIGINS = $webOrigin; FRONTEND_BASE_URL = $webOrigin; TICKETING_REQUIRE_VERIFIED_EMAIL = "true"
            TICKETING_QR_PRIVATE_KEY_PATH = (Join-Path $stateDir "ticket_signing_key.pem"); TICKETING_QR_REQUIRE_EXISTING_KEY = "false"
            OBJECT_STORAGE_ENDPOINT = "http://localhost:$($P.storage)"; OBJECT_STORAGE_APP_ACCESS_KEY = $s.storageAppKey; OBJECT_STORAGE_APP_SECRET_KEY = $s.storageAppSecret
            SPRING_FLYWAY_LOCATIONS = "classpath:db/migration"; SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS = "500"
            NOTIFICATION_WORKER_LEASE_SECONDS = "$LeaseSeconds" } + $mail + $noVnpay) }
}
function Start-Identity { $e = (Get-ProcEnv).identity; Start-QA "identity" "identity.jar" $root "java" @("-Xmx320m", "-jar", $jar.identity) $e }
function Start-Ticketing { $e = (Get-ProcEnv).ticketing; Start-QA "ticketing" "ticketing.jar" $root "java" @("-Xmx448m", "-jar", $jar.ticketing) $e }

if ($Action -eq "status") {
    docker ps -a --filter "label=$label" --format "{{.Names}}  {{.Status}}  {{.Ports}}"
    (Get-State).processes | ForEach-Object { "{0} PID {1} alive={2}" -f $_.name, $_.pid, [bool](Get-Process -Id $_.pid -ErrorAction SilentlyContinue) }
    return
}
if ($Action -eq "refresh-jars") { Update-Jars; Write-Output "jars refreshed"; return }
if ($Action -eq "stop-ticketing") { Stop-Recorded "ticketing"; return }
if ($Action -eq "stop-identity") { Stop-Recorded "identity"; return }
if ($Action -eq "start-ticketing") { Start-Ticketing; return }
if ($Action -eq "start-identity") { Start-Identity; return }
if ($Action -eq "old-identity-down") { docker rm -f qa-b10-identity-old | Out-Null; return }
if ($Action -eq "old-identity-up") {
    # the Development identity IMAGE (pre-BATCH-10 code: plaintext tokens in the event), on the QA database and QA broker only
    Stop-Recorded "identity"; $s = Get-Secrets; $e = (Get-ProcEnv).identity
    $envArgs = @(); foreach ($k in $e.Keys) { if ($k -notmatch '^(SPRING_DATASOURCE_URL|SPRING_KAFKA_BOOTSTRAP_SERVERS|SECURITY_JWT_PRIVATE_KEY_PATH|NOTIFICATION_)') { $envArgs += @("-e", "$k=$($e[$k])") } }
    docker run -d --name qa-b10-identity-old --label $label --network $net --memory 512m -p 127.0.0.1:$($P.identity):8087 @envArgs `
        -e "SPRING_DATASOURCE_URL=jdbc:postgresql://qa-b10-pg-identity:5432/identity_service" -e "SPRING_KAFKA_BOOTSTRAP_SERVERS=qa-b10-broker:29092" `
        -e "SERVER_PORT=8087" -e "MAIL_HOST=host.docker.internal" identity-service:dev-rev2 | Out-Null
    Write-Output "old identity image started on QA port $($P.identity)"; return
}
if ($Action -eq "down") {
    foreach ($rec in @((Get-State).processes)) { Stop-Recorded $rec.name }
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
Update-Jars
$tokenKey = [Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 } | ForEach-Object { [byte]$_ }))
$s = [pscustomobject]@{ pgSuper = New-Secret; identityDb = New-Secret; ticketingDb = New-Secret; authority = New-Secret 40; storageRoot = New-Secret 32
                        storageAppKey = "qaapp" + (New-Secret 10); storageAppSecret = New-Secret 32; tokenKey = $tokenKey }
$s | ConvertTo-Json | Set-Content $secretFile
Save-State ([pscustomobject]@{ processes = @() })   # written early so 'down' can clean up a half-built stack

docker network create --label $label $net | Out-Null
docker run -d --name qa-b10-zookeeper --label $label --network $net --memory 256m -e ZOOKEEPER_CLIENT_PORT=2181 -e KAFKA_HEAP_OPTS="-Xmx160m -Xms64m" confluentinc/cp-zookeeper:7.5.0 | Out-Null
docker run -d --name qa-b10-broker --label $label --network $net --memory 768m -p 127.0.0.1:$($P.kafka):9092 `
    -e KAFKA_BROKER_ID=1 -e KAFKA_ZOOKEEPER_CONNECT=qa-b10-zookeeper:2181 -e KAFKA_HEAP_OPTS="-Xmx384m -Xms192m" `
    -e KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=PLAINTEXT:PLAINTEXT,PLAINTEXT_HOST:PLAINTEXT -e KAFKA_LISTENERS=PLAINTEXT://0.0.0.0:29092,PLAINTEXT_HOST://0.0.0.0:9092 `
    -e KAFKA_ADVERTISED_LISTENERS=PLAINTEXT://qa-b10-broker:29092,PLAINTEXT_HOST://localhost:$($P.kafka) -e KAFKA_INTER_BROKER_LISTENER_NAME=PLAINTEXT `
    -e KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR=1 -e KAFKA_AUTO_CREATE_TOPICS_ENABLE=true confluentinc/cp-kafka:7.5.0 | Out-Null
docker run -d --name qa-b10-pg-identity --label $label --network $net --memory 256m -p 127.0.0.1:$($P.pgIdentity):5432 -e POSTGRES_PASSWORD=$($s.pgSuper) postgres:16-alpine | Out-Null
docker run -d --name qa-b10-pg-ticketing --label $label --network $net --memory 256m -p 127.0.0.1:$($P.pgTicketing):5432 -e POSTGRES_PASSWORD=$($s.pgSuper) postgres:16-alpine | Out-Null
docker run -d --name qa-b10-object-storage --label $label --network $net --memory 256m -p 127.0.0.1:$($P.storage):9000 `
    --health-cmd "curl -f http://localhost:9000/health" --health-interval 5s --health-timeout 5s --health-retries 10 --health-start-period 10s `
    -e RUSTFS_ACCESS_KEY=$($s.storageAppKey)root -e RUSTFS_SECRET_KEY=$($s.storageRoot) -e RUSTFS_ADDRESS=":9000" -e RUSTFS_CONSOLE_ENABLE=false -e RUSTFS_OBS_LOGGER_LEVEL=error `
    rustfs/rustfs@sha256:69bd3c4d8d79b74723bfd68c9fbd9085155d4d4b44a5a136d87502f3075cc68c | Out-Null

foreach ($pg in "qa-b10-pg-identity", "qa-b10-pg-ticketing") {
    for ($i = 0; $i -lt 40; $i++) { docker exec $pg pg_isready -U postgres 2>$null | Out-Null; if ($LASTEXITCODE -eq 0) { break }; Start-Sleep 2 }
}
Start-Sleep 3
docker exec qa-b10-pg-identity psql -U postgres -c "CREATE ROLE identity_app LOGIN PASSWORD '$($s.identityDb)'" -c "CREATE DATABASE identity_service OWNER identity_app" | Out-Null
docker exec qa-b10-pg-ticketing psql -U postgres -c "CREATE ROLE ticketing_app LOGIN PASSWORD '$($s.ticketingDb)'" -c "CREATE DATABASE ticketing_platform OWNER ticketing_app" | Out-Null

# one READ-ONLY dump of each Development database (pg_dump takes no write lock and changes nothing); the dump files live in %TEMP% and are deleted
foreach ($db in @(@{ n = "identity_service"; c = "qa-b10-pg-identity"; u = "identity_app"; p = $s.identityDb }, @{ n = "ticketing_platform"; c = "qa-b10-pg-ticketing"; u = "ticketing_app"; p = $s.ticketingDb })) {
    $f = "qa_b10_$($db.n).dump"
    docker exec $DevPostgres sh -c "pg_dump -U postgres -d $($db.n) -Fc --no-owner --no-acl -f /tmp/$f"
    $local = Join-Path $stateDir $f
    docker cp "${DevPostgres}:/tmp/$f" $local
    docker exec $DevPostgres rm -f "/tmp/$f"
    docker cp $local "$($db.c):/tmp/$f"
    docker exec -e PGPASSWORD=$($db.p) $db.c pg_restore -U $db.u -h 127.0.0.1 -d $db.n --no-owner --no-acl "/tmp/$f"
    Remove-Item $local -Force
    Write-Output "restored a copy of Development $($db.n) into $($db.c)"
}

$envFile = Join-Path $stateDir "qa-storage.env"
"OBJECT_STORAGE_APP_ACCESS_KEY=$($s.storageAppKey)`nOBJECT_STORAGE_APP_SECRET_KEY=$($s.storageAppSecret)" | Set-Content $envFile
for ($i = 0; $i -lt 30; $i++) { try { Invoke-WebRequest "http://127.0.0.1:$($P.storage)/health" -UseBasicParsing -TimeoutSec 2 | Out-Null; break } catch { Start-Sleep 2 } }
for ($i = 0; $i -lt 30; $i++) { if ((docker inspect -f '{{.State.Health.Status}}' qa-b10-object-storage) -eq "healthy") { break }; Start-Sleep 3 }
& (Join-Path $root "scripts\object-storage\provision.ps1") -Container qa-b10-object-storage -EnvFile $envFile | Out-Null

Write-Output "QA datasources: localhost:$($P.pgIdentity) | localhost:$($P.pgTicketing) ; kafka localhost:$($P.kafka) ; storage localhost:$($P.storage) (no secrets printed)"
Start-QA "mail" "dev-mail-capture" $root "node" @("backend/ticketing-platform/scripts/dev-mail-capture.mjs", "$($P.mail)") @{}
Start-Identity
Start-Ticketing
Write-Output "QA stack starting. Identity http://localhost:$($P.identity)  Ticketing http://localhost:$($P.ticketing)  (state: $stateFile)"
