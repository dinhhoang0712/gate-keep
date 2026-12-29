<#
 Local Hybrid - start. Runs identity-service + ticketing-platform FROM SOURCE-BUILT JARS on the host, against an ISOLATED database pair inside the
 EXISTING PostgreSQL container, Kafka topics prefixed "lh." on the EXISTING broker, a local mail sink (MAIL_MODE=CAPTURE) and Vite on a dedicated port.
 It never starts/stops/creates containers and never writes to Dev databases, Dev topics or Dev consumer groups.

   .\scripts\local-hybrid\start.ps1 -DryRun          # print the plan only (no docker/DB/Kafka change, nothing started)
   .\scripts\local-hybrid\start.ps1 [-Build]         # -Build runs mvnw package -DskipTests for the two services first
   .\scripts\local-hybrid\start.ps1 -SkipWeb         # backend only
#>
param([switch]$DryRun, [switch]$Build, [switch]$SkipWeb)
. (Join-Path $PSScriptRoot "lh.common.ps1")

$cfg = Get-DotEnv
Assert-EnvNames $cfg @("KAFKA_ADMIN_PASSWORD", "KAFKA_IDENTITY_PASSWORD", "KAFKA_TICKETING_PASSWORD", "OBJECT_STORAGE_APP_ACCESS_KEY", "OBJECT_STORAGE_APP_SECRET_KEY")

# ---- guard 1: consumer groups must be overridable (WP-BE-A) - otherwise we would join the Dev groups
$unfilled = @($LH.GroupEnv.Keys | Where-Object { $LH.GroupEnv[$_] -match '^<FILL' })
if ($unfilled.Count) {
    Write-Output "BLOCKED: consumer-group override names not filled in scripts/local-hybrid/lh.settings.ps1 ($($unfilled -join ', '))."
    Write-Output "         Wait for WP-BE-A, fill the three env names, then re-run. Starting without them would join the Dev groups (OBS-10)."
    if (-not $DryRun) { exit 2 }
}
# ---- guard 2: ports and jars
$ports = $LH.Ports.GetEnumerator() | Where-Object { -not ($SkipWeb -and $_.Key -eq "web") }
$busy = @($ports | Where-Object { -not (Test-PortFree $_.Value) } | ForEach-Object { "$($_.Key)=$($_.Value)" })
if ($busy.Count -and -not (Get-State)) { throw "ports already in use by something else: $($busy -join ', ')" }
$jarSrc = @{ identity = Join-Path $Root "backend\identity-service\target\identity-service-0.0.1-SNAPSHOT.jar"; ticketing = Join-Path $Root "backend\ticketing-platform\target\ticketing-platform-0.0.1-SNAPSHOT.jar" }

$plan = @(
    "DB   : create (if missing) role $($LH.IdentityDbRole)/$($LH.TicketingDbRole) and databases $($LH.IdentityDb)/$($LH.TicketingDb) in container '$($LH.PostgresContainer)', marked COMMENT '$($LH.Marker):<id>'",
    "Kafka: create topics $($LH.TopicPrefix)* (+ .DLT, 1 partition) and prefixed ACLs on container '$($LH.BrokerContainer)'; consumer groups $($LH.GroupPrefix)*",
    "Mail : node dev-mail-capture.mjs on 127.0.0.1:$($LH.Ports.mail)  (MAIL_MODE=CAPTURE)",
    "Proc : identity-service :$($LH.Ports.identity), ticketing-platform :$($LH.Ports.ticketing) (java -jar copies of the built jars)",
    "Web  : Vite on 127.0.0.1:$($LH.Ports.web) proxying /api/user -> identity, /api -> ticketing")
if ($DryRun) { $plan | ForEach-Object { Write-Output "PLAN $_" }; Write-Output "dry-run: nothing changed"; return }

Assert-Infra
$s = Get-Secrets
if ($Build) {
    Push-Location (Join-Path $Root "backend"); try { & .\mvnw.cmd -B -ntp -pl ticketing-platform,identity-service -am package -DskipTests; if ($LASTEXITCODE) { throw "maven build failed" } } finally { Pop-Location }
}
foreach ($k in $jarSrc.Keys) { if (-not (Test-Path $jarSrc[$k])) { throw "jar missing: $($jarSrc[$k]) (run with -Build, or: backend\mvnw.cmd -pl ticketing-platform,identity-service -am package -DskipTests)" } }
Initialize-State
if (-not (Get-State)) { Save-State ([pscustomobject]@{ instance = $s.instance; processes = @(); createdAt = (Get-Date).ToString("o") }) }   # written early so stop/teardown can clean a half start

# ---------------------------------------------------------------- 1. databases (existing container, new names)
foreach ($d in @(@{ db = $LH.IdentityDb; role = $LH.IdentityDbRole; pw = $s.identityDb }, @{ db = $LH.TicketingDb; role = $LH.TicketingDbRole; pw = $s.ticketingDb })) {
    $rc = Get-DbComment "role" $d.role; $dc = Get-DbComment "database" $d.db
    $roleExists = [bool](Invoke-Pg "SELECT 1 FROM pg_roles WHERE rolname='$($d.role)'"); $dbExists = [bool](Invoke-Pg "SELECT 1 FROM pg_database WHERE datname='$($d.db)'")
    if ($roleExists -and $rc -notlike "$($LH.Marker):*") { throw "role $($d.role) exists but was not created by local-hybrid; refusing" }
    if ($dbExists -and $dc -notlike "$($LH.Marker):*") { throw "database $($d.db) exists but was not created by local-hybrid; refusing" }
    if (-not $roleExists) { Invoke-Pg "CREATE ROLE $($d.role) LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD '$($d.pw)'" | Out-Null }
    else { Invoke-Pg "ALTER ROLE $($d.role) PASSWORD '$($d.pw)'" | Out-Null }                      # re-apply the local random password
    Invoke-Pg "COMMENT ON ROLE $($d.role) IS '$($LH.Marker):$($s.instance)'" | Out-Null
    if (-not $dbExists) { Invoke-Pg "CREATE DATABASE $($d.db) OWNER $($d.role)" | Out-Null }
    Invoke-Pg "COMMENT ON DATABASE $($d.db) IS '$($LH.Marker):$($s.instance)'" | Out-Null
    Invoke-Pg "REVOKE CONNECT ON DATABASE $($d.db) FROM PUBLIC" | Out-Null
    Write-Output "db ready: $($d.db) (owner $($d.role))"
}

# ---------------------------------------------------------------- 2. Kafka topics + ACLs (prefix lh.)
foreach ($t in $LH.Topics) {
    foreach ($name in (Get-TopicName $t), "$(Get-TopicName $t).DLT") {
        Invoke-Kafka @("kafka-topics", "--create", "--if-not-exists", "--topic", $name, "--partitions", "1", "--replication-factor", "1", "--config", "retention.ms=86400000") $cfg | Out-Null
    }
}
Invoke-Kafka @("kafka-acls", "--add", "--force", "--allow-principal", "User:$($LH.KafkaTicketingUser)", "--operation", "Read", "--operation", "Write", "--operation", "Describe",
               "--topic", $LH.TopicPrefix, "--resource-pattern-type", "prefixed") $cfg | Out-Null
Invoke-Kafka @("kafka-acls", "--add", "--force", "--allow-principal", "User:$($LH.KafkaIdentityUser)", "--operation", "Write", "--operation", "Describe",
               "--topic", $LH.TopicPrefix, "--resource-pattern-type", "prefixed") $cfg | Out-Null
Invoke-Kafka @("kafka-acls", "--add", "--force", "--allow-principal", "User:$($LH.KafkaTicketingUser)", "--operation", "Read",
               "--group", $LH.GroupPrefix, "--resource-pattern-type", "prefixed") $cfg | Out-Null
Write-Output "kafka ready: topics $($LH.TopicPrefix)* and ACLs (prefixed)"

# ---------------------------------------------------------------- 3. processes
function Set-ProcEnv([hashtable]$m) { foreach ($k in $m.Keys) { [Environment]::SetEnvironmentVariable($k, [string]$m[$k], "Process") } }
function Start-Proc($name, $expect, $workDir, $file, $argList) {
    $p = Start-Process -FilePath $file -ArgumentList $argList -WorkingDirectory $workDir -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $Logs "$name.log") -RedirectStandardError (Join-Path $Logs "$name.err.log")
    Add-Process $name $p.Id $expect
    Write-Output "started $name (PID $($p.Id), log $Logs\$name.log)"
}
function Get-Jaas([string]$user, [string]$pw) { "org.apache.kafka.common.security.scram.ScramLoginModule required username=`"$user`" password=`"$pw`";" }

$mail = @{ MAIL_MODE = "CAPTURE"; MAIL_HOST = "127.0.0.1"; MAIL_PORT = "$($LH.Ports.mail)"; MAIL_USERNAME = ""; MAIL_PASSWORD = ""; MAIL_SMTP_AUTH = "false"
           MAIL_STARTTLS = "false"; MAIL_STARTTLS_REQUIRED = "false"; MAIL_FROM = "no-reply@local-hybrid.local"; MAIL_ALLOW_ANY_RECIPIENT = "false"
           MAIL_RECIPIENT_ALLOWLIST = ""; NOTIFICATION_TOKEN_KEY = $s.tokenKey; NOTIFICATION_TOKEN_KEY_ID = "k1" }
$topicEnv = @{}; foreach ($t in $LH.Topics) { $topicEnv[(Get-TopicEnvName $t)] = Get-TopicName $t }
$idTopicEnv = @{}; foreach ($t in $LH.IdentityTopics) { $idTopicEnv[(Get-TopicEnvName $t)] = Get-TopicName $t }
$kafkaCommon = @{ SPRING_KAFKA_BOOTSTRAP_SERVERS = $LH.KafkaHost; SPRING_KAFKA_SECURITY_PROTOCOL = "SASL_PLAINTEXT"; SPRING_KAFKA_PROPERTIES_SASL_MECHANISM = "SCRAM-SHA-512" }
$idUrl = "jdbc:postgresql://localhost:5436/$($LH.IdentityDb)"; $tkUrl = "jdbc:postgresql://localhost:5436/$($LH.TicketingDb)"
foreach ($u in $idUrl, $tkUrl) { if ($u -notmatch '/[a-z_]+_lh$') { throw "refusing: datasource is not an isolated *_lh database" } }

# mail sink
$mailJs = Join-Path $Root "backend\ticketing-platform\scripts\dev-mail-capture.mjs"
Start-Proc "mail" "dev-mail-capture" $Root "node" @($mailJs, "$($LH.Ports.mail)")

# identity
Copy-Item $jarSrc.identity (Join-Path $JarDir "identity.jar") -Force
Set-ProcEnv ($kafkaCommon + $idTopicEnv + $mail + @{
    SPRING_DATASOURCE_URL = $idUrl; SPRING_DATASOURCE_USERNAME = $LH.IdentityDbRole; SPRING_DATASOURCE_PASSWORD = $s.identityDb
    SERVER_PORT = "$($LH.Ports.identity)"; SPRING_FLYWAY_LOCATIONS = "classpath:db/migration,classpath:db/dev-seed"
    SPRING_KAFKA_PROPERTIES_SASL_JAAS_CONFIG = (Get-Jaas $LH.KafkaIdentityUser $cfg["KAFKA_IDENTITY_PASSWORD"])
    SECURITY_INTERNAL_AUTHORITY_SHARED_SECRET = $s.authority; SECURITY_JWT_PRIVATE_KEY_PATH = (Join-Path $StateDir "identity_private_key.pem")
    SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS = "500"; AUDIT_RELAY_ENABLED = "false"
    CORS_ALLOWED_ORIGINS = $WebOrigin; FRONTEND_BASE_URL = $WebOrigin })
Start-Proc "identity" "identity\.jar" $Root "java" @("-Xmx320m", "-jar", (Join-Path $JarDir "identity.jar"))
if (-not (Wait-Http "http://127.0.0.1:$($LH.Ports.identity)/actuator/health")) { throw "identity-service did not become healthy; see $Logs\identity.err.log" }

# ticketing
Copy-Item $jarSrc.ticketing (Join-Path $JarDir "ticketing.jar") -Force
$groupEnv = @{}; foreach ($g in $LH.GroupEnv.Keys) { $groupEnv[$LH.GroupEnv[$g]] = $LH.GroupValue[$g] }
Set-ProcEnv ($kafkaCommon + $topicEnv + $groupEnv + $LH.SchedulerEnv + $mail + @{
    SPRING_DATASOURCE_URL = $tkUrl; SPRING_DATASOURCE_USERNAME = $LH.TicketingDbRole; SPRING_DATASOURCE_PASSWORD = $s.ticketingDb
    SERVER_PORT = "$($LH.Ports.ticketing)"
    SPRING_KAFKA_PROPERTIES_SASL_JAAS_CONFIG = (Get-Jaas $LH.KafkaTicketingUser $cfg["KAFKA_TICKETING_PASSWORD"])
    SECURITY_INTERNAL_AUTHORITY_SHARED_SECRET = $s.authority
    SECURITY_JWT_JWK_SET_URI = "http://localhost:$($LH.Ports.identity)/.well-known/jwks.json"; SECURITY_CURRENT_AUTHORITY_BASE_URL = "http://localhost:$($LH.Ports.identity)"
    CORS_ALLOWED_ORIGINS = $WebOrigin; FRONTEND_BASE_URL = $WebOrigin
    TICKETING_REQUIRE_VERIFIED_EMAIL = "true"
    TICKETING_QR_PRIVATE_KEY_PATH = (Join-Path $StateDir "ticket_signing_key.pem"); TICKETING_QR_REQUIRE_EXISTING_KEY = "false"
    OBJECT_STORAGE_ENDPOINT = "http://localhost:9000"; OBJECT_STORAGE_APP_ACCESS_KEY = $cfg["OBJECT_STORAGE_APP_ACCESS_KEY"]; OBJECT_STORAGE_APP_SECRET_KEY = $cfg["OBJECT_STORAGE_APP_SECRET_KEY"]
    SPRING_FLYWAY_LOCATIONS = "classpath:db/migration"; AUDIT_RELAY_ENABLED = "false"
    TICKETING_PAYMENT_PROVIDER = "mock"; TICKETING_PAYMENT_MOCK_ENABLED = "true"; TICKETING_PAYMENT_MOCK_CUSTOMER_CHECKOUT_ENABLED = "true"; TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME = "true"
    TICKETING_PAYMENT_VNPAY_ENABLED = "false"; TICKETING_PAYMENT_VNPAY_INITIATION_ENABLED = "false"; TICKETING_PAYMENT_VNPAY_RECOVERY_ENABLED = "false"
    TICKETING_PAYMENT_VNPAY_REFUND_ENABLED = "false"; VNPAY_TMN_CODE = ""; VNPAY_HASH_SECRET = ""; VNPAY_RETURN_URL = ""
    TICKETING_RATE_LIMIT_RESERVATIONS = "200"; TICKETING_RATE_LIMIT_PAYMENTS = "200" })
Start-Proc "ticketing" "ticketing\.jar" $Root "java" @("-Xmx448m", "-jar", (Join-Path $JarDir "ticketing.jar"))
if (-not (Wait-Http "http://127.0.0.1:$($LH.Ports.ticketing)/actuator/health")) { throw "ticketing-platform did not become healthy; see $Logs\ticketing.err.log" }

# ---------------------------------------------------------------- 4. Vite
if (-not $SkipWeb) {
    $fe = Join-Path $Root "frontend"
    if (-not (Test-Path (Join-Path $fe "node_modules\vite"))) { throw "frontend\node_modules missing: run 'npm ci' in frontend first" }
    Set-ProcEnv @{ LH_WEB_PORT = "$($LH.Ports.web)"; LH_IDENTITY_TARGET = "http://127.0.0.1:$($LH.Ports.identity)"; LH_TICKETING_TARGET = "http://127.0.0.1:$($LH.Ports.ticketing)"
                   LH_FRONTEND_DIR = $fe; VITE_USER_SERVICE_URL = $WebOrigin; VITE_TICKETING_SERVICE_URL = $WebOrigin }
    Start-Proc "web" "dev-server\.mjs" $fe "node" @((Join-Path $PSScriptRoot "dev-server.mjs"))
    if (-not (Wait-Http $WebOrigin 60)) { throw "Vite did not start; see $Logs\web.err.log" }
}
Write-Output "READY  web $WebOrigin | identity :$($LH.Ports.identity) | ticketing :$($LH.Ports.ticketing) | mail inbox: .local\dev-mail (.eml)"
Write-Output "next: .\scripts\local-hybrid\seed.ps1 -Mode apply"
