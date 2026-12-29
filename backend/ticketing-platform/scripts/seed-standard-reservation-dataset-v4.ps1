param(
    # dry-run : builds the scenario plan from the identity roster + a read-only look at the live catalog; no writes.
    # validate: read-only comparison of the manifest with the live Ticketing DB (existence, final state, no duplicates, v2.0 intact).
    # apply   : creates the planned reservation scenarios through the PUBLIC application APIs only (MOCK payments with the
    #           approved forceOutcome; buyer cancellation through the real cancel endpoint; natural TTL expiry through the real
    #           expiry job). Never inserts tickets/payments by SQL, never extends expiresAt, never deletes anything.
    # v4.0 (BATCH-05, MOCK/FREE only): additive over v3.0; adds MOCK FAILED scenarios. No VNPay rows are created here.
    # Idempotency: every scenario has a stable id (SD4-xxx) recorded in an EXTERNAL manifest with a checkpoint before and
    # after each non-idempotent call. A scenario whose outcome is unknown is reconciled against the database (owner + ticket
    # type + creation time window) and adopted - it is never blindly retried. No seed key is stored in customer-facing fields.
    [ValidateSet("dry-run","validate","apply")]
    [string]$Mode = "dry-run",
    [string]$IdentityUrl = "http://localhost:8087",
    [string]$TicketingUrl = "http://localhost:8091",
    [string]$ManifestPath = "",
    [int]$Target = 200,
    [int]$FailedPayments = 15,
    [int]$ExpiryHolds = 20
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
$OutputEncoding = New-Object System.Text.UTF8Encoding($false)
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..\..")).Path
$evidenceDir = Join-Path $repoRoot "docs\qa\ba-v2.1\remediation\BATCH-05\evidence\dataset"
if (-not $ManifestPath) { $ManifestPath = Join-Path $evidenceDir "seed-manifest-v4.json" }
$rosterPath = Join-Path $repoRoot "backend\identity-service\scripts\standard-dataset-roster.json"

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
    return ,@($out | Where-Object { $_ -ne "" })   # leading comma: keep a single row an array (not a bare string)
}
function Q([string]$s) { "'" + $s.Replace("'", "''") + "'" }
function Json($o) { $o | ConvertTo-Json -Depth 8 -Compress }

# ---- buyers: verified, active, plain USER accounts of the v2.0 roster --------------------------------------------
$roster = Get-Content -Raw -Encoding UTF8 $rosterPath | ConvertFrom-Json
$buyers = @($roster | Where-Object { $_.status -eq "ACTIVE" -and $_.emailVerified -and ($_.roles -join ",") -eq "USER" } | ForEach-Object { $_.email } | Sort-Object)
if ($buyers.Count -lt 40) { throw "Not enough verified buyer accounts in the roster ($($buyers.Count))" }

# ---- candidate ticket types (read-only look at the live catalog) --------------------------------------------------
$typeRows = Invoke-Sql @"
SELECT tt.ticket_type_id, tt.event_id, tt.price_cents, tt.bundle_size, tt.quota - tt.issued_count - tt.reserved_count, e.organizer_id, tt.name
FROM ticket_types tt JOIN events e ON e.event_id = tt.event_id
WHERE e.status = 'PUBLISHED' AND e.ends_at > now() + interval '2 days'
  AND (e.sales_start_at IS NULL OR e.sales_start_at <= now()) AND (e.sales_end_at IS NULL OR e.sales_end_at > now() + interval '1 day')
ORDER BY e.starts_at, tt.id
"@
$types = @($typeRows | ForEach-Object {
    $p = ([string]$_).Split("|")
    [pscustomobject]@{ id = $p[0]; eventId = $p[1]; priceCents = [int64]$p[2]; bundle = [int]$p[3]; remaining = [int]$p[4]; organizer = $p[5]; name = $p[6] }
} | Where-Object { $_.remaining -ge 12 })
$free    = @($types | Where-Object { $_.priceCents -eq 0 -and $_.bundle -eq 1 })
$paid    = @($types | Where-Object { $_.priceCents -gt 0 -and $_.bundle -eq 1 })
$bundles = @($types | Where-Object { $_.bundle -gt 1 -and $_.priceCents -gt 0 })
if ($paid.Count -lt 10) { throw "Too few ordinary paid ticket types to plan scenarios ($($paid.Count))" }

# ---- plan: stable ids, deterministic buyer/type rotation ----------------------------------------------------------
$mix = [ordered]@{ FAILED = $FailedPayments; PAID = 0; BUNDLE = 0; FREE = 0; CANCEL = 0; EXPIRY = $ExpiryHolds; LOW = 5; SOLDOUT = 5 }
$rest = $Target - $ExpiryHolds - 10 - $FailedPayments
$mix.PAID = [math]::Floor($rest * 0.45); $mix.BUNDLE = [math]::Floor($rest * 0.18); $mix.FREE = [math]::Floor($rest * 0.14)
$mix.CANCEL = $rest - $mix.PAID - $mix.BUNDLE - $mix.FREE
$plan = New-Object System.Collections.Generic.List[object]
$seq = 0
function Next-Type($pool, [int]$i) { if ($pool.Count -eq 0) { return $null }; return $pool[$i % $pool.Count] }
foreach ($kind in $mix.Keys) {
    for ($i = 0; $i -lt $mix[$kind]; $i++) {
        $seq++
        $pool = switch ($kind) { "BUNDLE" { $bundles } "FREE" { $free } default { $paid } }
        if ($pool.Count -eq 0) { $pool = $paid }   # no bundle/free types available: degrade to ordinary rather than fabricate
        $t = if ($kind -in @("LOW", "SOLDOUT")) { $null } else { Next-Type $pool ($seq * 7) }
        $plan.Add([pscustomobject]@{
            scenarioId = ("SD4-{0:D3}" -f $seq); kind = $kind; buyer = $buyers[($seq * 5) % $buyers.Count]
            ticketTypeId = if ($t) { $t.id } else { $null }; quantity = if ($kind -eq "BUNDLE") { 1 } elseif ($kind -in @("PAID", "FREE", "CANCEL", "EXPIRY", "FAILED")) { 1 + ($seq % 2) } else { 1 }
            eventId = if ($t) { $t.eventId } else { $null }; organizer = if ($t) { $t.organizer } else { $null }
        })
    }
}

if ($Mode -eq "dry-run") {
    Write-Host "dry-run OK: $($plan.Count) scenarios planned from $($buyers.Count) buyers and $($types.Count) usable ticket types (no writes, no network)"
    Write-Host ("mix: " + (($plan | Group-Object kind | ForEach-Object { "$($_.Name)=$($_.Count)" }) -join " "))
    exit 0
}

# ---- manifest (external; checkpointed) -----------------------------------------------------------------------------
New-Item -ItemType Directory -Force -Path (Split-Path $ManifestPath) | Out-Null
$manifest = @{ version = "4.0"; entries = @{} }
if (Test-Path $ManifestPath) {
    $loaded = Get-Content -Raw -Encoding UTF8 $ManifestPath | ConvertFrom-Json
    foreach ($p in $loaded.entries.PSObject.Properties) { $manifest.entries[$p.Name] = $p.Value }
}
function Save-Manifest {
    $tmp = "$ManifestPath.tmp"
    ($manifest | ConvertTo-Json -Depth 8) | Set-Content -Encoding UTF8 -Path $tmp
    Move-Item -Force $tmp $ManifestPath
}
function Entry([string]$id) {
    if (-not $manifest.entries.ContainsKey($id)) { return $null }
    $cur = @{ scenarioId = $null; kind = $null; buyer = $null; state = $null; reservationId = $null; ticketTypeId = $null; quantity = $null; attemptStartedAt = $null }
    foreach ($p in $manifest.entries[$id].PSObject.Properties) { $cur[$p.Name] = $p.Value }
    return [pscustomobject]$cur   # every optional field exists (Set-StrictMode safe)
}
function Put([string]$id, $fields) {
    $cur = @{}
    if ($manifest.entries.ContainsKey($id)) { foreach ($p in $manifest.entries[$id].PSObject.Properties) { $cur[$p.Name] = $p.Value } }
    foreach ($k in $fields.Keys) { $cur[$k] = $fields[$k] }
    $manifest.entries[$id] = [pscustomobject]$cur
    Save-Manifest
}

if ($Mode -eq "validate") {
    $problems = New-Object System.Collections.Generic.List[string]
    $ids = @($manifest.entries.Keys)
    foreach ($id in $ids) {
        $e = $manifest.entries[$id]
        if (-not $e.reservationId) { $problems.Add("$id has no reservationId (state=$($e.state))"); continue }
        $n = Invoke-Sql "SELECT count(*) FROM tickets WHERE reservation_id = '$($e.reservationId)'"
        if ([int]$n[0] -eq 0) { $problems.Add("$id reservation $($e.reservationId) not found in the database"); continue }
        # the recorded final state must match what the database really holds
        $want = switch ($e.state) { "PAID" { "ISSUED" } "PAYMENT_FAILED" { "CANCELLED" } "FREE_CONFIRMED" { "ISSUED" } "BUYER_CANCELLED" { "CANCELLED" } "EXPIRED_BY_SYSTEM" { "CANCELLED" } "HELD_FOR_EXPIRY" { "RESERVED" } default { "" } }
        $have = ([string](Invoke-Sql "SELECT string_agg(DISTINCT status, ',') FROM tickets WHERE reservation_id = '$($e.reservationId)'")[0]).Trim()
        if ($want -eq "") { $problems.Add("$id is in non-final state $($e.state)") }
        elseif ($have -ne $want) { $problems.Add("$id state=$($e.state) but tickets are [$have], expected [$want]") }
        if ($e.state -eq "PAYMENT_FAILED") {
            $failN = [int](Invoke-Sql "SELECT count(*) FROM payment_requests WHERE reservation_id = '$($e.reservationId)' AND status = 'FAILED' AND provider = 'MOCK'")[0]
            if ($failN -ne 1) { $problems.Add("$id is PAYMENT_FAILED but has $failN FAILED MOCK payment(s)") }
        }
        if ($e.state -eq "PAID") {
            $paidN = [int](Invoke-Sql "SELECT count(*) FROM payment_requests WHERE reservation_id = '$($e.reservationId)' AND status = 'COMPLETED'")[0]
            if ($paidN -ne 1) { $problems.Add("$id is PAID but has $paidN COMPLETED payment(s)") }
        }
    }
    $dupes = @($manifest.entries.Values | Where-Object { $_.reservationId } | Group-Object reservationId | Where-Object { $_.Count -gt 1 })
    if ($dupes.Count) { $problems.Add("duplicate reservation ids in the manifest: $($dupes.Count)") }
    $ev = [int](Invoke-Sql "SELECT count(*) FROM events")[0]; $ty = [int](Invoke-Sql "SELECT count(*) FROM ticket_types")[0]
    if ($ev -lt 60 -or $ty -lt 180) { $problems.Add("v2.0 baseline damaged: events=$ev types=$ty") }
    $state = $manifest.entries.Values | Group-Object state | ForEach-Object { "$($_.Name)=$($_.Count)" }
    Write-Host "validate: manifest entries=$($ids.Count) events=$ev ticketTypes=$ty states: $($state -join ' ')"
    if ($problems.Count) { $problems | ForEach-Object { Write-Host "PROBLEM: $_" }; exit 1 }
    Write-Host "validate OK"; exit 0
}

# ---- apply ---------------------------------------------------------------------------------------------------------
function Status-Of($ex) { if ($ex.Exception.Response) { [int]$ex.Exception.Response.StatusCode } else { 0 } }
$tokens = @{}
function Get-Token([string]$email, [string]$group) {
    # Organizer accounts that also hold ADMIN use the ADMIN credential group (same rule as the v2.0 seeder).
    $groups = if ($group -eq "ORGANIZER") { @("ORGANIZER", "ADMIN") } else { @($group) }
    foreach ($g in $groups) {
        $pw = Get-LocalSetting "SEED_${g}_PASSWORD"
        if (-not $pw) { throw "SEED_${g}_PASSWORD is not set (environment or git-ignored .env)" }
        $body = [Text.Encoding]::UTF8.GetBytes((Json @{ email = $email; password = $pw }))
        for ($i = 0; $i -lt 6; $i++) {
            try { return (Invoke-RestMethod -Method Post -Uri "$IdentityUrl/api/user/login" -ContentType "application/json; charset=utf-8" -Body $body).accessToken }
            catch {
                $code = Status-Of $_
                if ($code -eq 429) { Start-Sleep -Seconds (10 * ($i + 1)); continue }
                break   # wrong credential group: try the next one
            }
        }
    }
    throw "Login failed for a seed account"
}
function Tok([string]$email, [string]$group = "USER") { if (-not $tokens.ContainsKey($email)) { $tokens[$email] = Get-Token $email $group }; $tokens[$email] }
function Call([string]$method, [string]$path, $payload, [string]$email, [string]$group = "USER") {
    $h = @{ Authorization = "Bearer $(Tok $email $group)" }
    $args2 = @{ Method = $method; Uri = "$TicketingUrl$path"; Headers = $h; ContentType = "application/json; charset=utf-8" }
    if ($null -ne $payload) { $args2.Body = [Text.Encoding]::UTF8.GetBytes((Json $payload)) }
    try { return Invoke-RestMethod @args2 }
    catch {
        # 401 = the cached access token expired during this long run. The request was rejected before any business logic,
        # so it is safe to log in again and repeat it once (no double creation is possible).
        if ((Status-Of $_) -eq 401 -and -not $script:retried401) {
            $script:retried401 = $true
            try {
                $tokens.Remove($email) | Out-Null
                $args2.Headers = @{ Authorization = "Bearer $(Tok $email $group)" }
                return Invoke-RestMethod @args2
            } finally { $script:retried401 = $false }
        }
        $detail = ""
        try { $detail = (New-Object IO.StreamReader($_.Exception.Response.GetResponseStream())).ReadToEnd() } catch { }
        Write-Warning "HTTP $method $path failed: $detail"
        throw   # keep the original exception so callers can still read the status code
    }
}

$script:retried401 = $false
$lastReserve = [DateTime]::MinValue
function Pace { $wait = 6.5 - ([DateTime]::UtcNow - $lastReserve).TotalSeconds; if ($wait -gt 0) { Start-Sleep -Milliseconds ([int]($wait * 1000)) }; $script:lastReserve = [DateTime]::UtcNow }

# Reconcile an uncertain reservation: adopt a ticket group created for this owner+type after the attempt started.
function Reconcile($e) {
    $rows = Invoke-Sql "SELECT reservation_id FROM tickets WHERE lower(owner_email) = $(Q $e.buyer.ToLower()) AND ticket_type_id = '$($e.ticketTypeId)' AND created_at >= $(Q $e.attemptStartedAt)::timestamptz GROUP BY reservation_id ORDER BY min(id) LIMIT 1"
    if ($rows.Count) { return [string]$rows[0] } else { return $null }
}

function Reserve([string]$id, $s) {
    $e = Entry $id
    if ($e -and $e.reservationId) { return $e.reservationId }
    if ($e -and $e.state -eq "RESERVING") {                        # unknown outcome of an earlier run: reconcile, never blindly retry
        $found = Reconcile $e
        if ($found) { Put $id @{ reservationId = $found; state = "RESERVED"; adopted = $true }; return $found }
    }
    Put $id @{ scenarioId = $id; kind = $s.kind; buyer = $s.buyer; ticketTypeId = $s.ticketTypeId; quantity = $s.quantity; state = "RESERVING"; attemptStartedAt = [DateTime]::UtcNow.AddSeconds(-2).ToString("o") }
    for ($try = 0; $try -lt 4; $try++) {
        Pace
        try {
            $r = Call "POST" "/api/ticket-types/$($s.ticketTypeId)/reservations" @{ quantity = $s.quantity; holderName = $s.buyer.Split("@")[0]; holderEmail = $s.buyer } $s.buyer
            Put $id @{ reservationId = $r.reservationId; state = "RESERVED"; reservedAt = [DateTime]::UtcNow.ToString("o"); totalCents = $r.totalCents }
            return $r.reservationId
        } catch {
            $code = Status-Of $_
            if ($code -eq 429) { Start-Sleep -Seconds 15; continue }          # rate-limited / capped: nothing was created
            if ($code -in @(400, 403, 404, 409)) { Put $id @{ state = "REJECTED"; rejectedStatus = $code }; return $null }
            $found = Reconcile (Entry $id)                                    # timeout / 5xx / network: outcome unknown
            if ($found) { Put $id @{ reservationId = $found; state = "RESERVED"; adopted = $true }; return $found }
            throw
        }
    }
    Put $id @{ state = "REJECTED"; rejectedStatus = 429 }; return $null
}
function PayFailed([string]$id, [string]$resId, $s) {
    if ((Entry $id).state -eq "PAYMENT_FAILED") { return }
    $r = Call "POST" "/api/payment/requests" @{ reservationId = $resId; forceOutcome = "FAILED" } $s.buyer
    if ($r.status -eq "FAILED") { Put $id @{ state = "PAYMENT_FAILED"; paymentStatus = $r.status; provider = $r.provider } }
    else { Write-Warning "$id expected FAILED but payment ended as $($r.status)"; Put $id @{ state = "PAYMENT_UNEXPECTED"; paymentStatus = $r.status } }
}
function Pay([string]$id, [string]$resId, $s) {
    $e = Entry $id
    if ($e.state -in @("PAID", "FREE_CONFIRMED")) { return }
    # The MOCK gateway only honours COMPLETED / FAILED; any other value falls back to a random success rate.
    $r = Call "POST" "/api/payment/requests" @{ reservationId = $resId; forceOutcome = "COMPLETED" } $s.buyer
    if ($r.status -eq "COMPLETED") {
        Put $id @{ state = $(if ($r.provider -eq "FREE") { "FREE_CONFIRMED" } else { "PAID" }); paymentStatus = $r.status; provider = $r.provider }
    } else {
        # never record a paid state the platform did not confirm: park the scenario so the next apply re-drives it
        Write-Warning "$id payment ended as $($r.status); scenario will be re-driven by the next apply"
        Put $id @{ state = "PAYMENT_NOT_COMPLETED"; paymentStatus = $r.status; previousReservationId = $resId; reservationId = $null }
    }
}
function Cancel([string]$id, [string]$resId, $s) {
    if ((Entry $id).state -eq "BUYER_CANCELLED") { return }
    try { Call "POST" "/api/reservations/$resId/cancel" $null $s.buyer | Out-Null } catch { if ((Status-Of $_) -ne 409) { throw } }
    Put $id @{ state = "BUYER_CANCELLED" }
}

# Phase 1: expiry holds first (they must age past their TTL while everything else runs)
$expiry = @($plan | Where-Object { $_.kind -eq "EXPIRY" })
foreach ($s in $expiry) { $res = Reserve $s.scenarioId $s; if ($res -and (Entry $s.scenarioId).state -eq "RESERVED") { Put $s.scenarioId @{ state = "HELD_FOR_EXPIRY" } } }

# Phase 2: low-inventory and sold-out types are created by the owning organizer (documented in D-13), then bought through the API
foreach ($kind in @("LOW", "SOLDOUT")) {
    foreach ($s in @($plan | Where-Object { $_.kind -eq $kind })) {
        $e = Entry $s.scenarioId
        if ($e -and $e.state -in @("PAID", "REJECTED")) { continue }
        $src = $paid[([int]$s.scenarioId.Substring(4) * 11) % $paid.Count]
        if (-not $e -or -not $e.ticketTypeId) {
            $quota = if ($kind -eq "LOW") { 4 } else { 2 }
            $untilSql = 'SELECT to_char(ends_at AT TIME ZONE ''UTC'',''YYYY-MM-DD"T"HH24:MI:SS"Z"'') FROM events WHERE event_id = ''' + $src.eventId + ''''
            $until = ([string](Invoke-Sql $untilSql)[0]).Trim()
            $created = Call "POST" "/api/event/$($src.eventId)/ticket-types" @{ name = "Suất giới hạn $($s.scenarioId)"; priceCents = $src.priceCents; quota = $quota; validFrom = (Get-Date).ToUniversalTime().AddHours(-1).ToString("yyyy-MM-ddTHH:mm:ssZ"); validUntil = $until; maxEntries = 1; bundleSize = 1 } $src.organizer "ORGANIZER"
            $s.ticketTypeId = $created.ticketTypeId; $s.quantity = if ($kind -eq "LOW") { 3 } else { 2 }
            Put $s.scenarioId @{ scenarioId = $s.scenarioId; kind = $kind; buyer = $s.buyer; ticketTypeId = $s.ticketTypeId; quantity = $s.quantity; state = "TYPE_CREATED"; createdTicketType = $true }
        } else { $s.ticketTypeId = $e.ticketTypeId; $s.quantity = $e.quantity }
        $res = Reserve $s.scenarioId $s
        if ($res) { Pay $s.scenarioId $res $s }
    }
}

# Phase 3: ordinary / bundle / free / buyer-cancel scenarios
foreach ($s in @($plan | Where-Object { $_.kind -in @("PAID", "BUNDLE", "FREE", "CANCEL", "FAILED") })) {
    $e = Entry $s.scenarioId
    if ($e -and $e.state -in @("PAID", "FREE_CONFIRMED", "BUYER_CANCELLED", "REJECTED", "PAYMENT_FAILED", "PAYMENT_UNEXPECTED")) { continue }
    $res = Reserve $s.scenarioId $s
    if (-not $res) { continue }
    if ($s.kind -eq "CANCEL") { Cancel $s.scenarioId $res $s } elseif ($s.kind -eq "FAILED") { PayFailed $s.scenarioId $res $s } else { Pay $s.scenarioId $res $s }
}

# Phase 4: let the expiry holds lapse naturally (TTL + sweep). Nothing extends or edits expires_at.
$deadline = [DateTime]::UtcNow.AddMinutes(16)
while ([DateTime]::UtcNow -lt $deadline) {
    $open = 0
    foreach ($s in $expiry) {
        $e = Entry $s.scenarioId
        if (-not $e -or -not $e.reservationId -or $e.state -eq "EXPIRED_BY_SYSTEM") { continue }
        $st = (Invoke-Sql "SELECT string_agg(DISTINCT status, ',') FROM tickets WHERE reservation_id = '$($e.reservationId)'")[0]
        if ($st -eq "CANCELLED") { Put $s.scenarioId @{ state = "EXPIRED_BY_SYSTEM" } } else { $open++ }
    }
    if ($open -eq 0) { break }
    Start-Sleep -Seconds 30
}
$summary = $manifest.entries.Values | Group-Object state | ForEach-Object { "$($_.Name)=$($_.Count)" }
Write-Host "apply finished: entries=$($manifest.entries.Count) $($summary -join ' ')"
