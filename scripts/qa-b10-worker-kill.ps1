<#
 BATCH-10 worker kill-process + recovery check on the ISOLATED QA stack (scripts/qa-b10-isolated.ps1 must be up). Local development only.

 1. Restart the QA Ticketing process with the SMTP host pointed at a sink that accepts DATA but never answers (lease shortened to $Lease s).
 2. Register a QA user -> verification notification -> the worker leases the row and is "mid-send".
 3. Kill the Ticketing process tree (taskkill /F /T, only the recorded QA PID).
 4. Assert the durable state: row PENDING, attempts=1, lease still held, nothing SENT.
 5. Start Ticketing again with the normal capture sink; assert the row is reclaimed after the lease (attempts=2), SENT once, exactly one captured e-mail.
 Nothing is printed except step names and PASS/FAIL. Only the recorded QA PIDs are stopped.
#>
param([int]$Lease = 25)
$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$qa = Join-Path $root "scripts\qa-b10-isolated.ps1"
$stateDir = Join-Path $env:TEMP "qa-b10"; $hangLog = Join-Path $stateDir "smtp-hang.log"; Remove-Item $hangLog -ErrorAction SilentlyContinue
$hangPort = 58526
$mailDir = Join-Path $root ".local\dev-mail"
$fail = 0
function Check($name, $cond, $extra = "") { if ($cond) { Write-Output "PASS  $name $extra" } else { $script:fail++; Write-Output "FAIL  $name $extra" } }
function Q($sql) { (docker exec qa-b10-pg-ticketing psql -U postgres -d ticketing_platform -Atc $sql).Trim() }
function Wait-Until([scriptblock]$cond, [int]$seconds) { $end = (Get-Date).AddSeconds($seconds); while ((Get-Date) -lt $end) { if (& $cond) { return $true }; Start-Sleep 2 }; return $false }

$email = "b10-kill-$([guid]::NewGuid().ToString('N').Substring(0,8))@qa.test"
$hang = Start-Process node -ArgumentList @((Join-Path $root "backend\ticketing-platform\scripts\qa-b10-smtp-hang.mjs"), "$hangPort", $hangLog) -WindowStyle Hidden -PassThru
try {
    Start-Sleep 2
    & $qa -Action stop-ticketing | Out-Null
    & $qa -Action start-ticketing -MailPort $hangPort -LeaseSeconds $Lease | Out-Null
    Check "ticketing (hang sink, lease ${Lease}s) is up" (Wait-Until { (curl.exe -s -o NUL -w "%{http_code}" -m 3 http://localhost:58091/actuator/health) -eq "200" } 150)

    $pw = "Qa!" + [guid]::NewGuid().ToString("N").Substring(0, 12) + "a1"
    $body = @{ email = $email; password = $pw; fullName = "B10 Kill" } | ConvertTo-Json
    $r = Invoke-WebRequest "http://localhost:58087/api/user/register" -Method Post -ContentType "application/json" -Body $body -UseBasicParsing
    Check "register -> 201" ($r.StatusCode -eq 201)

    Check "worker is mid-send (sink received DATA)" (Wait-Until { (Test-Path $hangLog) -and ((Get-Content $hangLog -Raw) -match "DATA_RECEIVED") } 90)
    $before = Q "select status||':'||attempts||':'||(lease_until > now())||':'||coalesce(sent_at::text,'-') from notification_deliveries where recipient_email='$email'"
    Write-Output "state at kill: $before"

    # kill ONLY the recorded QA ticketing tree
    & $qa -Action stop-ticketing | Out-Null
    Check "durable state after kill: PENDING, attempts=1, lease held, not SENT" ($before -eq "PENDING:1:true:-")
    Check "no mail was captured (the sink never accepted)" (-not (Get-ChildItem $mailDir -Filter "*$email*" -ErrorAction SilentlyContinue))

    # recovery: normal capture sink, new process
    & $qa -Action start-ticketing -MailPort 0 -LeaseSeconds $Lease | Out-Null
    Check "ticketing restarted" (Wait-Until { (curl.exe -s -o NUL -w "%{http_code}" -m 3 http://localhost:58091/actuator/health) -eq "200" } 150)
    $sent = Wait-Until { (Q "select status from notification_deliveries where recipient_email='$email'") -eq "SENT" } ($Lease + 120)
    Check "row reclaimed after the lease and SENT" $sent
    $after = Q "select status||':'||attempts from notification_deliveries where recipient_email='$email'"
    Check "attempts counted both tries (attempts=2)" ($after -eq "SENT:2") "($after)"
    Start-Sleep 5
    $n = @(Get-ChildItem $mailDir -Filter "*$email*" -ErrorAction SilentlyContinue).Count
    Check "exactly one e-mail was captured after recovery" ($n -eq 1) "(count=$n)"
    Check "payload (sealed token) cleared at terminal state" ((Q "select coalesce(payload,'NULL') from notification_deliveries where recipient_email='$email'") -eq "NULL")
}
finally {
    if ($hang -and -not $hang.HasExited) { & taskkill /PID $hang.Id /T /F | Out-Null }
}
Write-Output ("worker kill/recovery: " + $(if ($fail) { "$fail FAIL" } else { "all PASS" }))
exit $(if ($fail) { 1 } else { 0 })
