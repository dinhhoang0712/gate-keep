param(
    # dry-run : read-only. Selects accounts, prints the deterministic fixture plan, records the baseline and writes the PLAN manifest.
    # validate: read-only. Compares the apply manifest with the live Ticketing DB, checks the lineage invariants, reconciles
    #           count deltas against the baseline and verifies the protected unresolved VNPay payment is untouched.
    # apply   : creates the fixtures ONLY through the public application APIs (reserve -> MOCK settle -> transfer / void / cancel /
    #           check-in). It never inserts or updates tickets/payments/cases by SQL, never creates a VNPay success or a refund,
    #           never edits or deletes a baseline row. Safe to resume: every step is recorded in the manifest and re-checked.
    # BATCH-06 Dataset v5.0 (additive over v4.0). MOCK only. Needs the backend started with the temporary MOCK forceOutcome hook.
    [ValidateSet("dry-run","validate","apply")]
    [string]$Mode = "dry-run",
    [string]$IdentityUrl = "http://localhost:8087",
    [string]$TicketingUrl = "http://localhost:8091",
    [string]$ManifestPath = ""
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
$OutputEncoding = New-Object System.Text.UTF8Encoding($false)
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..\..")).Path
$evidenceDir = Join-Path $repoRoot "docs\qa\batch-06\evidence\dataset"
if (-not $ManifestPath) { $ManifestPath = Join-Path $evidenceDir "seed-manifest-v5.json" }
$planPath = Join-Path $evidenceDir "seed-plan-v5.json"
$rosterPath = Join-Path $repoRoot "backend\identity-service\scripts\standard-dataset-roster.json"
$PROTECTED_PAYMENT = "d6344a95-3f9e-476f-8191-be5268d0a915"
$PROTECTED_RESERVATION = "5b57661f-e469-4cf3-b726-d7d245ea3154"

function Get-LocalSetting([string]$name) {
    $v = [Environment]::GetEnvironmentVariable($name)
    if ($v) { return $v }
    $envFile = Join-Path $repoRoot ".env"
    if (Test-Path $envFile) {
        $m = Select-String -Path $envFile -Pattern "^$name=(.*)$" | Select-Object -First 1
        if ($m) { return $m.Matches[0].Groups[1].Value.Trim() }
    }
    return ""
}
function Invoke-Sql([string]$sql) {
    $out = $sql | docker exec -i postgres-ticketing-platform psql -U postgres -d ticketing_platform -v ON_ERROR_STOP=1 -tA -F "|"
    if ($LASTEXITCODE -ne 0) { throw "psql failed" }
    return ,@($out | Where-Object { $_ -ne "" })
}
function Scalar([string]$sql) { return ([string](Invoke-Sql $sql)[0]).Trim() }
function Json($o) { $o | ConvertTo-Json -Depth 8 -Compress }

# ---- accounts (deterministic): verified USER-only accounts for buyers/recipients, one ORGANIZER, one ADMIN -------------------------
$roster = Get-Content -Raw -Encoding UTF8 $rosterPath | ConvertFrom-Json
function Roles($a) { ($a.roles | Sort-Object) -join "," }
$userOnly = @($roster | Where-Object { $_.status -eq "ACTIVE" -and $_.emailVerified -and (Roles $_) -eq "USER" } | ForEach-Object { $_.email } | Sort-Object)
$organizer = @($roster | Where-Object { $_.status -eq "ACTIVE" -and $_.emailVerified -and (Roles $_) -eq "ORGANIZER" } | ForEach-Object { $_.email } | Sort-Object)[0]
$admin = @($roster | Where-Object { $_.status -eq "ACTIVE" -and $_.emailVerified -and ($_.roles -contains "ADMIN") } | ForEach-Object { $_.email } | Sort-Object)[0]
if ($userOnly.Count -lt 40 -or -not $organizer -or -not $admin) { throw "roster does not provide the required accounts" }
# buyers b1..b8 and recipients r1..r6: fixed offsets in the sorted roster so a re-run selects the same accounts
$b = 1..8 | ForEach-Object { $userOnly[30 + $_] }
$r = 1..6 | ForEach-Object { $userOnly[50 + $_] }

$plan = [ordered]@{
    version = "5.0"; generatedFor = "BATCH-06"; provider = "MOCK only (no VNPay success, no provider refund)"
    accounts = [ordered]@{ organizer = $organizer; admin = $admin; buyers = $b; recipients = $r }
    events = @("EVT-A (normal, transfer fixtures)", "EVT-B (cancelled to open non-financial cases)")
    scenarios = [ordered]@{
        "DS5-01" = "buyer1: original ISSUED ticket, never transferred"
        "DS5-02" = "buyer2: first transfer to recipient1 (count 1); parent TRANSFERRED"
        "DS5-03" = "buyer3: second transfer chain buyer3->recipient2->recipient3 (count 2)"
        "DS5-04" = "recipient3: third transfer attempt -> expected 409 TRANSFER_LIMIT (negative evidence, no writes)"
        "DS5-05" = "historical TRANSFERRED tickets = parents of DS5-02/03/06"
        "DS5-06" = "buyer4->recipient4 transfer; old QR rejected at a temporary global gate, new QR accepted; gate revoked afterwards"
        "DS5-07" = "buyer5: administrative VOID with reason (MOCK, no event cancellation)"
        "DS5-08" = "EVT-B cancelled with two issued MOCK tickets (buyer6, buyer7): two CAPTURE_ON_CANCELLED_EVENT_ISSUED cases; buyer6 ticket VOIDed by admin -> case closed NON_FINANCIAL_MOCK; buyer7 case stays open"
    }
    notInMainDb = @("DS5-09 refund-related ops cases (simulator, isolated DB only)", "DS5-10 boundary events (clock-controlled isolated DB)", "DS5-11 event-scoped designated device (blocks transfer/void by D-15; isolated test instead)")
    expectedDelta = [ordered]@{ events = 2; ticket_types = 2; reservations = 7; payments = 7; tickets = 11; financial_cases = 2; checkin_devices = 1 }
}
function Counts {
    $o = [ordered]@{}
    foreach ($t in @("events", "ticket_types", "payment_requests", "tickets", "voided_tickets", "checkin_records", "checkin_devices", "payment_financial_cases", "payment_dispositions")) { $o[$t] = [int](Scalar "SELECT count(*) FROM $t") }
    $o["reservations"] = [int](Scalar "SELECT count(DISTINCT reservation_id) FROM tickets")
    $o["refunded_tickets"] = [int](Scalar "SELECT count(*) FROM tickets WHERE status = 'REFUNDED'")
    $o["refunded_payments"] = [int](Scalar "SELECT count(*) FROM payment_requests WHERE status = 'REFUNDED'")
    return $o
}
function Protected-State { Scalar "SELECT p.payment_request_id||'~'||p.reservation_id||'~'||p.amount_cents||'~'||p.status||'~'||p.provider||'~'||p.provider_environment||'~'||p.refund_state||'~'||(SELECT string_agg(DISTINCT t.status, ',') FROM tickets t WHERE t.reservation_id = p.reservation_id) FROM payment_requests p WHERE p.payment_request_id = '$PROTECTED_PAYMENT'" }
$EXPECTED_PROTECTED = "$PROTECTED_PAYMENT~$PROTECTED_RESERVATION~12000000~PENDING~VNPAY~VNPAY_SANDBOX~NONE~RESERVED"

if ((Protected-State) -ne $EXPECTED_PROTECTED) { throw "PROTECTED VNPay payment differs from the approved state - refusing to continue" }

if ($Mode -eq "dry-run") {
    New-Item -ItemType Directory -Force -Path $evidenceDir | Out-Null
    $plan["baselineCounts"] = Counts
    ($plan | ConvertTo-Json -Depth 8) | Set-Content -Encoding UTF8 -Path $planPath
    Write-Host "dry-run OK (no writes except the plan file): $planPath"
    Write-Host ("baseline: " + (($plan["baselineCounts"].GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" }) -join " "))
    Write-Host ("expected delta: " + (($plan.expectedDelta.GetEnumerator() | ForEach-Object { "$($_.Key)=+$($_.Value)" }) -join " "))
    exit 0
}

# ---- manifest ------------------------------------------------------------------------------------------------------------------
New-Item -ItemType Directory -Force -Path $evidenceDir | Out-Null
$manifest = [ordered]@{ version = "5.0"; baselineCounts = $null; steps = [ordered]@{}; observations = [ordered]@{} }
if (Test-Path $ManifestPath) {
    $loaded = Get-Content -Raw -Encoding UTF8 $ManifestPath | ConvertFrom-Json
    $manifest.baselineCounts = $loaded.baselineCounts
    foreach ($p in $loaded.steps.PSObject.Properties) { $d = [ordered]@{}; foreach ($q in $p.Value.PSObject.Properties) { $d[$q.Name] = $q.Value }; $manifest.steps[$p.Name] = $d }
    foreach ($p in $loaded.observations.PSObject.Properties) { $manifest.observations[$p.Name] = $p.Value }
}
function Save-Manifest { ($manifest | ConvertTo-Json -Depth 8) | Set-Content -Encoding UTF8 -Path "$ManifestPath.tmp"; Move-Item -Force "$ManifestPath.tmp" $ManifestPath }
function Step([string]$k) { if ($manifest.steps.Contains($k)) { return $manifest.steps[$k] } else { return $null } }
function Put([string]$k, $v) { $manifest.steps[$k] = $v; Save-Manifest }
function Obs([string]$k, $v) { $manifest.observations[$k] = $v; Save-Manifest }

if ($Mode -eq "validate") {
    $problems = New-Object System.Collections.Generic.List[string]
    if (-not $manifest.baselineCounts) { $problems.Add("no baseline in the manifest (apply has not run)") }
    # lineage invariants over the WHOLE table (read-only)
    $inv = [ordered]@{
        "transfer_count outside 0..2"                 = "SELECT count(*) FROM tickets WHERE transfer_count NOT BETWEEN 0 AND 2"
        "NULL root"                                    = "SELECT count(*) FROM tickets WHERE root_ticket_id IS NULL"
        "orphan root"                                  = "SELECT count(*) FROM tickets t WHERE NOT EXISTS (SELECT 1 FROM tickets r WHERE r.ticket_id = t.root_ticket_id)"
        "more than one ISSUED per lineage"             = "SELECT count(*) FROM (SELECT root_ticket_id FROM tickets WHERE status='ISSUED' GROUP BY 1 HAVING count(*) > 1) x"
        "duplicate successor"                          = "SELECT count(*) FROM (SELECT transferred_from FROM tickets WHERE transferred_from IS NOT NULL GROUP BY 1 HAVING count(*) > 1) x"
        "child disagrees with parent (root/event/type/reservation/count)" = "SELECT count(*) FROM tickets c JOIN tickets p ON p.ticket_id = c.transferred_from WHERE c.root_ticket_id <> p.root_ticket_id OR c.event_id <> p.event_id OR c.ticket_type_id <> p.ticket_type_id OR c.reservation_id IS DISTINCT FROM p.reservation_id OR c.transfer_count <> p.transfer_count + 1"
        "parent of a transfer not TRANSFERRED"          = "SELECT count(*) FROM tickets c JOIN tickets p ON p.ticket_id = c.transferred_from WHERE p.status <> 'TRANSFERRED'"
        "TRANSFERRED without successor"                = "SELECT count(*) FROM tickets p WHERE p.status='TRANSFERRED' AND NOT EXISTS (SELECT 1 FROM tickets c WHERE c.transferred_from = p.ticket_id)"
        "lineage cycle"                                = "WITH RECURSIVE w(id, start, depth) AS (SELECT ticket_id, ticket_id, 0 FROM tickets WHERE transferred_from IS NOT NULL UNION ALL SELECT t.transferred_from, w.start, w.depth + 1 FROM w JOIN tickets t ON t.ticket_id = w.id WHERE t.transferred_from IS NOT NULL AND w.depth < 5) SELECT count(*) FROM w WHERE id = start AND depth > 0"
    }
    foreach ($k in $inv.Keys) { $n = [int](Scalar $inv[$k]); if ($n -ne 0) { $problems.Add("invariant violated: $k = $n") } }
    # per-step expectations
    foreach ($k in @("DS5-01", "DS5-02", "DS5-03", "DS5-06", "DS5-07", "DS5-08a", "DS5-08b")) {
        $e = Step $k
        if (-not $e) { $problems.Add("$k not applied"); continue }
        foreach ($f in @("ticketId")) { if (-not $e.$f) { $problems.Add("$k has no $f") } }
    }
    $s01 = Step "DS5-01"; if ($s01 -and (Scalar "SELECT status||'/'||transfer_count FROM tickets WHERE ticket_id='$($s01.ticketId)'") -ne "ISSUED/0") { $problems.Add("DS5-01 not ISSUED/0") }
    foreach ($k in @("DS5-02", "DS5-06")) { $e = Step $k; if ($e) {
        if ((Scalar "SELECT status FROM tickets WHERE ticket_id='$($e.ticketId)'") -ne "TRANSFERRED") { $problems.Add("$k parent not TRANSFERRED") }
        if ((Scalar "SELECT status||'/'||transfer_count FROM tickets WHERE ticket_id='$($e.newTicketId)'") -ne "ISSUED/1") { $problems.Add("$k child not ISSUED/1") } } }
    $s03 = Step "DS5-03"; if ($s03) {
        if ((Scalar "SELECT status||'/'||transfer_count FROM tickets WHERE ticket_id='$($s03.thirdTicketId)'") -ne "ISSUED/2") { $problems.Add("DS5-03 second child not ISSUED/2") }
        if ((Scalar "SELECT count(*) FROM tickets WHERE root_ticket_id='$($s03.ticketId)'") -ne "3") { $problems.Add("DS5-03 lineage size != 3") } }
    $s04 = Step "DS5-04"; if (-not $s04 -or $s04.httpStatus -ne 409 -or $s04.code -ne "TRANSFER_LIMIT") { $problems.Add("DS5-04 negative evidence missing") }
    $s07 = Step "DS5-07"; if ($s07 -and (Scalar "SELECT status FROM tickets WHERE ticket_id='$($s07.ticketId)'") -ne "VOID") { $problems.Add("DS5-07 not VOID") }
    $s8a = Step "DS5-08a"; $s8b = Step "DS5-08b"
    if ($s8a) { if ((Scalar "SELECT state||'/'||coalesce(close_reason,'-') FROM payment_financial_cases c JOIN payment_requests p USING (payment_request_id) JOIN tickets t ON t.reservation_id = p.reservation_id WHERE t.ticket_id='$($s8a.ticketId)'") -ne "CLOSED/NON_FINANCIAL_MOCK") { $problems.Add("DS5-08a case not closed NON_FINANCIAL_MOCK") } }
    if ($s8b) { if ((Scalar "SELECT state FROM payment_financial_cases c JOIN payment_requests p USING (payment_request_id) JOIN tickets t ON t.reservation_id = p.reservation_id WHERE t.ticket_id='$($s8b.ticketId)'") -ne "OPEN") { $problems.Add("DS5-08b case not OPEN") } }
    # count reconciliation
    $now = Counts
    $delta = [ordered]@{}
    if ($manifest.baselineCounts) {
        foreach ($k in $now.Keys) { $delta[$k] = $now[$k] - [int]$manifest.baselineCounts.$k }
        foreach ($k in $plan.expectedDelta.Keys) {
            $col = $k; if ($k -eq "payments") { $col = "payment_requests" }; if ($k -eq "financial_cases") { $col = "payment_financial_cases" }
            if ($delta[$col] -ne $plan.expectedDelta[$k]) { $problems.Add("delta $col expected +$($plan.expectedDelta[$k]) but is +$($delta[$col])") }
        }
        if ($delta["refunded_tickets"] -ne 0 -or $delta["refunded_payments"] -ne 0) { $problems.Add("a REFUNDED row was created") }
    }
    if ((Protected-State) -ne $EXPECTED_PROTECTED) { $problems.Add("PROTECTED payment changed") }
    Write-Host ("deltas vs baseline: " + (($delta.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" }) -join " "))
    if ($problems.Count) { $problems | ForEach-Object { Write-Host "PROBLEM: $_" }; exit 1 }
    Write-Host "validate OK"; exit 0
}

# ---- apply ---------------------------------------------------------------------------------------------------------------------
if (-not $manifest.baselineCounts) { $manifest.baselineCounts = Counts; Save-Manifest }
$cap = (Invoke-RestMethod -Uri "$TicketingUrl/actuator/health").status
if ($cap -ne "UP") { throw "ticketing backend is not UP" }

function Status-Of($ex) { if ($ex.Exception.Response) { [int]$ex.Exception.Response.StatusCode } else { 0 } }
$tokens = @{}
function Tok([string]$email, [string]$group) {
    if ($tokens.ContainsKey($email)) { return $tokens[$email] }
    $pw = Get-LocalSetting "SEED_${group}_PASSWORD"
    if (-not $pw) { throw "SEED_${group}_PASSWORD is not set" }
    for ($i = 0; $i -lt 6; $i++) {
        try {
            $t = (Invoke-RestMethod -Method Post -Uri "$IdentityUrl/api/user/login" -ContentType "application/json; charset=utf-8" -Body ([Text.Encoding]::UTF8.GetBytes((Json @{ email = $email; password = $pw })))).accessToken
            $tokens[$email] = $t; return $t
        } catch { if ((Status-Of $_) -eq 429) { Start-Sleep -Seconds (10 * ($i + 1)); continue }; throw }
    }
    throw "login failed"
}
function Call([string]$method, [string]$path, $payload, [string]$email, [string]$group = "USER") {
    $args2 = @{ Method = $method; Uri = "$TicketingUrl$path"; Headers = @{ Authorization = "Bearer $(Tok $email $group)" }; ContentType = "application/json; charset=utf-8" }
    if ($null -ne $payload) { $args2.Body = [Text.Encoding]::UTF8.GetBytes((Json $payload)) }
    try { return Invoke-RestMethod @args2 } catch {
        if ((Status-Of $_) -eq 401) { $tokens.Remove($email) | Out-Null; $args2.Headers = @{ Authorization = "Bearer $(Tok $email $group)" }; return Invoke-RestMethod @args2 }
        throw
    }
}
function Err-Body($ex) { try { return ((New-Object IO.StreamReader($ex.Exception.Response.GetResponseStream())).ReadToEnd() | ConvertFrom-Json) } catch { return $null } }
$lastReserve = [DateTime]::MinValue
function Pace { $w = 6.5 - ([DateTime]::UtcNow - $script:lastReserve).TotalSeconds; if ($w -gt 0) { Start-Sleep -Milliseconds ([int]($w * 1000)) }; $script:lastReserve = [DateTime]::UtcNow }

function Wait-Issued([string]$reservationId) {
    for ($i = 0; $i -lt 60; $i++) {
        $st = Scalar "SELECT string_agg(DISTINCT status, ',') FROM tickets WHERE reservation_id = '$reservationId'"
        if ($st -eq "ISSUED") { return }
        Start-Sleep -Seconds 2
    }
    throw "reservation $reservationId was not issued in time"
}
function Buy([string]$key, [string]$buyer, [string]$typeId) {
    $e = Step $key
    if ($e -and $e.ticketId) { return $e.ticketId }
    Pace
    $res = Call "POST" "/api/ticket-types/$typeId/reservations" @{ quantity = 1; holderName = $buyer.Split("@")[0]; holderEmail = $buyer } $buyer
    $pay = Call "POST" "/api/payment/requests" @{ reservationId = $res.reservationId; forceOutcome = "COMPLETED" } $buyer
    if ($pay.status -ne "COMPLETED") { throw "$key payment ended as $($pay.status)" }
    Wait-Issued $res.reservationId
    $tid = [string]$res.tickets[0].ticketId
    Put $key ([ordered]@{ ticketId = $tid; reservationId = $res.reservationId; buyer = $buyer; paymentProvider = $pay.provider })
    return $tid
}
function Transfer([string]$ticketId, [string]$from, [string]$to) {
    return (Call "POST" "/api/ticket/$ticketId/transfer" @{ toEmail = $to; holderName = $to.Split("@")[0] } $from)
}

# fixtures: two events (organizer API) with one ticket type each
function Make-Event([string]$key, [string]$name) {
    $e = Step $key
    if ($e) { return $e }
    $starts = (Get-Date).ToUniversalTime().AddDays(20); $ends = $starts.AddHours(5)
    $ev = Call "POST" "/api/event" @{ name = $name; venue = "Dataset v5.0 venue"; description = "BATCH-06 ticket lifecycle fixture"; startsAt = $starts.ToString("yyyy-MM-ddTHH:mm:ssZ"); endsAt = $ends.ToString("yyyy-MM-ddTHH:mm:ssZ"); status = "PUBLISHED"; category = "OTHER" } $organizer "ORGANIZER"
    $ty = Call "POST" "/api/event/$($ev.eventId)/ticket-types" @{ name = "Dataset v5.0 admission"; priceCents = 10000000; quota = 40; validFrom = (Get-Date).ToUniversalTime().AddHours(-1).ToString("yyyy-MM-ddTHH:mm:ssZ"); validUntil = $ends.ToString("yyyy-MM-ddTHH:mm:ssZ"); maxEntries = 1; bundleSize = 1 } $organizer "ORGANIZER"
    $v = [ordered]@{ eventId = $ev.eventId; ticketTypeId = $ty.ticketTypeId }
    Put $key $v
    return $v
}
$evA = Make-Event "EVT-A" "Dataset v5.0 - ticket lifecycle A"
$evB = Make-Event "EVT-B" "Dataset v5.0 - ticket lifecycle B (cancelled)"

# DS5-01
Buy "DS5-01" $b[0] $evA.ticketTypeId | Out-Null

# DS5-02: first transfer
$t = Buy "DS5-02" $b[1] $evA.ticketTypeId
$e = Step "DS5-02"
if (-not $e.Contains("newTicketId")) {
    $x = Transfer $t $b[1] $r[0]
    $e = [ordered]@{}; foreach ($p in (Step "DS5-02").GetEnumerator()) { $e[$p.Key] = $p.Value }
    $e.newTicketId = [string]$x.newTicketId; $e.recipient = $r[0]; Put "DS5-02" $e
}

# DS5-03: second transfer in a chain, then DS5-04 the rejected third
$t = Buy "DS5-03" $b[2] $evA.ticketTypeId
$e = Step "DS5-03"
if (-not $e.Contains("thirdTicketId")) {
    $x1 = Transfer $t $b[2] $r[1]
    $x2 = Transfer ([string]$x1.newTicketId) $r[1] $r[2]
    $c = [ordered]@{}; foreach ($p in (Step "DS5-03").GetEnumerator()) { $c[$p.Key] = $p.Value }
    $c.secondTicketId = [string]$x1.newTicketId; $c.thirdTicketId = [string]$x2.newTicketId; $c.recipients = @($r[1], $r[2]); Put "DS5-03" $c
}
$e = Step "DS5-03"
if (-not (Step "DS5-04")) {
    try { Transfer $e.thirdTicketId $r[2] $r[3] | Out-Null; Put "DS5-04" ([ordered]@{ httpStatus = 200; code = $null }) }
    catch { $body = Err-Body $_; Put "DS5-04" ([ordered]@{ httpStatus = (Status-Of $_); code = $(if ($body) { $body.code } else { $null }) }) }
}

# DS5-06: old QR rejected, new QR accepted at a temporary global gate (revoked afterwards)
$t = Buy "DS5-06" $b[3] $evA.ticketTypeId
$e = Step "DS5-06"
if (-not $e.Contains("newTicketId")) {
    $oldQr = (Call "GET" "/api/ticket/$t" $null $b[3]).qrPayload
    $x = Transfer $t $b[3] $r[3]
    $newQr = (Call "GET" "/api/ticket/$($x.newTicketId)" $null $r[3]).qrPayload
    $dev = Call "POST" "/api/checkin/devices" @{ label = "Dataset v5.0 verification gate (revoked)" } $admin "ADMIN"
    function Scan($qr) { (Invoke-RestMethod -Method Post -Uri "$TicketingUrl/api/checkin" -Headers @{ "X-Device-Key" = $dev.apiKey } -ContentType "application/json" -Body (Json @{ qrPayload = $qr; idempotencyKey = [guid]::NewGuid().ToString(); clientCheckinAt = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ") })).outcome }
    $oldOutcome = Scan $oldQr
    $newOutcome = Scan $newQr
    Call "PATCH" "/api/checkin/devices/$($dev.deviceId)/revoke" $null $admin "ADMIN" | Out-Null
    $c = [ordered]@{}; foreach ($p in (Step "DS5-06").GetEnumerator()) { $c[$p.Key] = $p.Value }
    $c.newTicketId = [string]$x.newTicketId; $c.recipient = $r[3]; $c.oldQrOutcome = $oldOutcome; $c.newQrOutcome = $newOutcome; $c.deviceId = $dev.deviceId; Put "DS5-06" $c
}

# DS5-07: administrative VOID with a reason (never REFUNDED)
$t = Buy "DS5-07" $b[4] $evA.ticketTypeId
if ((Scalar "SELECT status FROM tickets WHERE ticket_id='$t'") -eq "ISSUED") {
    Call "PATCH" "/api/ticket/$t/status" @{ status = "VOID"; reason = "Dataset v5.0 administrative void (non-financial MOCK order)" } $admin "ADMIN" | Out-Null
}

# DS5-08: cancelled event with issued MOCK tickets -> non-financial disposition
$ta = Buy "DS5-08a" $b[5] $evB.ticketTypeId
$tb = Buy "DS5-08b" $b[6] $evB.ticketTypeId
if ((Scalar "SELECT status FROM events WHERE event_id='$($evB.eventId)'") -ne "CANCELLED") {
    Call "PATCH" "/api/event/$($evB.eventId)" @{ status = "CANCELLED"; cancelReason = "Dataset v5.0 fixture: cancelled event" } $organizer "ORGANIZER" | Out-Null
}
if ((Scalar "SELECT status FROM tickets WHERE ticket_id='$ta'") -eq "ISSUED") {
    Call "PATCH" "/api/ticket/$ta/status" @{ status = "VOID"; reason = "Dataset v5.0 event cancelled - non-financial disposition (MOCK)" } $admin "ADMIN" | Out-Null
}
Obs "completedAt" ([DateTime]::UtcNow.ToString("o"))
Write-Host "apply finished; run -Mode validate"
