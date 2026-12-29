<#
 Starts the local development runtime from source, reusing the existing Docker infrastructure
 (Postgres 5436/5437, Kafka 9092). Secrets are read from the git-ignored root .env and passed to the
 child processes via environment variables only; nothing is printed.
 Email safety: a local SMTP sink (dev-mail-capture.mjs) is always started first and the services are
 pointed at it, so no real email can be sent. Payment capabilities (MOCK / VNPay Sandbox) follow the .env switches.
 Usage: .\scripts\start-local.ps1 [-Services mail,identity,ticketing,web]   Logs: .local\runtime\
#>
param([string[]]$Services = @("mail","identity","ticketing","web"))
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$logs = Join-Path $root ".local\runtime"; New-Item -ItemType Directory -Force $logs | Out-Null

$cfg = @{}
foreach ($line in Get-Content (Join-Path $root ".env")) {
    if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') { $cfg[$Matches[1]] = $Matches[2].Trim() }
}
function Need($k) { if (-not $cfg[$k]) { throw "$k missing in .env" }; $cfg[$k] }
function Start-Svc($name, $workDir, $file, $argList, $envMap) {
    foreach ($k in $envMap.Keys) { [Environment]::SetEnvironmentVariable($k, $envMap[$k], "Process") }
    Start-Process -FilePath $file -ArgumentList $argList -WorkingDirectory $workDir -WindowStyle Hidden `
        -RedirectStandardOutput (Join-Path $logs "$name.log") -RedirectStandardError (Join-Path $logs "$name.err.log") | Out-Null
    Write-Output "started $name (log: .local\runtime\$name.log)"
}
$mail = @{ MAIL_HOST="127.0.0.1"; MAIL_PORT="2525"; MAIL_USERNAME=""; MAIL_PASSWORD=""; MAIL_SMTP_AUTH="false"; MAIL_STARTTLS="false"; MAIL_FROM="no-reply@reliableticket.local" }

if ($Services -contains "mail") {
    Start-Svc "mail-capture" $root "node" @("backend/ticketing-platform/scripts/dev-mail-capture.mjs","2525") @{}
}
if ($Services -contains "identity") {
    Start-Svc "identity" (Join-Path $root "backend\identity-service") "cmd.exe" @("/c",".\mvnw.cmd -B -ntp -q spring-boot:run") @{
        SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:5436/identity_service"; SPRING_DATASOURCE_PASSWORD=(Need "IDENTITY_DB_PASSWORD")
        SECURITY_INTERNAL_AUTHORITY_SHARED_SECRET=(Need "INTERNAL_AUTHORITY_SHARED_SECRET")
        SPRING_FLYWAY_LOCATIONS=(Need "IDENTITY_SERVICE_FLYWAY_LOCATIONS"); SPRING_KAFKA_BOOTSTRAP_SERVERS="localhost:9092"
        # Optional local-only relaxation so browser test runs are not throttled (default is 5 per 60s per IP per route).
        SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS=$(if ($cfg["SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS"]) { $cfg["SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS"] } else { "5" })
    }
}
if ($Services -contains "ticketing") {
    # NOTE: the committed topology is ONE postgres container on host port 5436 holding both databases (the
    # application.properties defaults and docker-compose are correct for it). This workstation still runs the
    # legacy split containers, where Ticketing's database listens on 5437, hence the explicit override here.
    $e = @{
        SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:5437/ticketing_platform"; SPRING_DATASOURCE_PASSWORD=(Need "TICKETING_DB_PASSWORD")
        SECURITY_INTERNAL_AUTHORITY_SHARED_SECRET=(Need "INTERNAL_AUTHORITY_SHARED_SECRET"); SPRING_KAFKA_BOOTSTRAP_SERVERS="localhost:9092"
        SECURITY_JWT_JWK_SET_URI="http://localhost:8087/.well-known/jwks.json"; SECURITY_CURRENT_AUTHORITY_BASE_URL="http://localhost:8087"
        CORS_ALLOWED_ORIGINS="http://localhost:5173"; FRONTEND_BASE_URL="http://localhost:5173"
        # Object storage (RustFS container "object-storage", loopback 9000); least-privilege application credentials only.
        OBJECT_STORAGE_ENDPOINT="http://localhost:9000"; OBJECT_STORAGE_APP_ACCESS_KEY=(Need "OBJECT_STORAGE_APP_ACCESS_KEY"); OBJECT_STORAGE_APP_SECRET_KEY=(Need "OBJECT_STORAGE_APP_SECRET_KEY")
        TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME=$(if ($cfg["TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME"]) { $cfg["TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME"] } else { "false" })
    } + $mail
    # Payment capabilities and VNPay merchant values come from the ignored .env (never printed); unset keys keep code defaults.
    foreach ($k in 'TICKETING_PAYMENT_MOCK_ENABLED','TICKETING_PAYMENT_MOCK_CUSTOMER_CHECKOUT_ENABLED','TICKETING_PAYMENT_MOCK_AUTHORIZED_ACCOUNTS','TICKETING_PAYMENT_VNPAY_ENABLED','TICKETING_PAYMENT_VNPAY_INITIATION_ENABLED','TICKETING_PAYMENT_VNPAY_RECOVERY_ENABLED','TICKETING_PAYMENT_VNPAY_REFUND_ENABLED','TICKETING_PAYMENT_VNPAY_ENVIRONMENT','VNPAY_TMN_CODE','VNPAY_HASH_SECRET','VNPAY_RETURN_URL','VNPAY_PAY_URL','VNPAY_API_URL') {
        if ($cfg[$k]) { $e[$k] = $cfg[$k] }
    }
    # Optional dedicated JVM truststore (JDK cacerts + extra public CA roots, e.g. Sectigo R46 needed for sandbox.vnpayment.vn on older JDK builds). Public certificates only; the file is git-ignored.
    $trust = (Join-Path $root ".local\runtime\ticketing-truststore.jks") -replace '\\','/'
    $mvnArgs = "-B -ntp -q spring-boot:run"
    if (Test-Path $trust) { $mvnArgs += " `"-Dspring-boot.run.jvmArguments=-Djavax.net.ssl.trustStore=$trust -Djavax.net.ssl.trustStorePassword=changeit`"" }
    Start-Svc "ticketing" (Join-Path $root "backend\ticketing-platform") "cmd.exe" @("/c",".\mvnw.cmd $mvnArgs") $e
}
if ($Services -contains "web") {
    Start-Svc "web" (Join-Path $root "frontend") "cmd.exe" @("/c","npm run dev -- --host localhost --port 5173") @{
        VITE_USER_SERVICE_URL="http://localhost:8087"; VITE_TICKETING_SERVICE_URL="http://localhost:8091" }
}
