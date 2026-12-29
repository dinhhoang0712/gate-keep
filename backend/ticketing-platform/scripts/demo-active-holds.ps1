param(
    # dry-run : plans the demo holds from the live catalog (read-only SQL); no writes, no logins.
    # apply   : creates FRESH holds through the public reservation API only (real 10-minute server TTL).
    # validate: read-only; reports how many demo holds are still active and checks counters/ownership integrity.
    # Holds are TRANSIENT demonstration data: the server expiry job releases them ~10 minutes after creation.
    # This tool never edits expiresAt, never inserts rows by SQL, never bypasses authentication, authority,
    # rate limits, inventory checks or the per-account cap. Re-run `apply` to refresh the demo.
    [ValidateSet("dry-run","apply","validate")]
    [string]$Mode = "dry-run",
    [string]$IdentityUrl = "http://localhost:8087",
    [string]$TicketingUrl = "http://localhost:8091",
    [string]$ManifestPath = "",
    # Optional scenario: one account fills its 10-ticket cap with several holds and then proves the 11th is refused (409).
    [switch]$IncludeCap
)
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..\..")).Path
if (-not $ManifestPath) { $ManifestPath = Join-Path $repoRoot "docs\qa\ba-v2.1\remediation\BATCH-04\evidence\dataset\demo-holds-manifest.json" }
$rosterPath = Join-Path $repoRoot "backend\identity-service\scripts\standard-dataset-roster.json"

function Get-LocalSetting([string]$name) {
    $v = [Environment]::GetEnvironmentVariable($name); if ($v) { return $v }
    $envFile = Join-Path $repoRoot ".env"
    if (Test-Path $envFile) { $m = Select-String -Path $envFile -Pattern "^$name=(.*)$" | Select-Object -First 1; if ($m) { return $m.Matches[0].Groups[1].Value.Trim() } }
    return ""
}
function Invoke-Sql([string]$sql) {
    $out = $sql | docker exec -i postgres-ticketing-platform psql -U postgres -d ticketing_platform -v ON_ERROR_STOP=1 -tA -F "|"
    if ($LASTEXITCODE -ne 0) { throw "psql failed" }
    return ,@($out | Where-Object { $_ -ne "" })
}
function Json($o) { $o | ConvertTo-Json -Depth 6 -Compress }

# Held tickets per owner right now (physical RESERVED tickets) - used to pick buyers that still have cap headroom.
function Held-By([string]$email) { [int](Invoke-Sql "SELECT count(*) FROM tickets WHERE status='RESERVED' AND lower(holder_email)=lower('$($email.Replace("'","''"))')")[0] }

$roster = Get-Content -Raw -Encoding UTF8 $rosterPath | ConvertFrom-Json
$buyers = @($roster | Where-Object { $_.status -eq "ACTIVE" -and $_.emailVerified -and ($_.roles -join ",") -eq "USER" } | ForEach-Object { $_.email } | Sort-Object)

if ($Mode -eq "validate") {
    if (-not (Test-Path $ManifestPath)) { Write-Host "validate: no demo manifest yet (run apply)"; exit 0 }
    $m = Get-Content -Raw -Encoding UTF8 $ManifestPath | ConvertFrom-Json
    $problems = @(); $active = 0; $released = 0
    foreach ($h in $m.holds) {
        $row = Invoke-Sql "SELECT string_agg(DISTINCT status,','), count(*), max(reservation_expires_at) FROM tickets WHERE reservation_id='$($h.reservationId)'"
        $p = ([string]$row[0]).Split("|")
        if ([int]$p[1] -eq 0) { $problems += "reservation $($h.reservationId) not found"; continue }
        if ($p[0] -eq "RESERVED") { $active++ } elseif ($p[0] -eq "CANCELLED") { $released++ } else { $problems += "reservation $($h.reservationId) in unexpected state [$($p[0])]" }
    }
    $bad = [int](Invoke-Sql "SELECT count(*) FROM ticket_types WHERE reserved_count < 0 OR issued_count < 0 OR reserved_count + issued_count > quota")[0]
    if ($bad) { $problems += "$bad ticket types violate counter bounds" }
    $mismatch = [int](Invoke-Sql @"
SELECT count(*) FROM ticket_types tt WHERE tt.reserved_count <> (SELECT count(*) FROM tickets t WHERE t.ticket_type_id = tt.ticket_type_id AND t.status='RESERVED')
"@)[0]
    if ($mismatch) { $problems += "$mismatch ticket types have reserved_count different from RESERVED tickets" }
    Write-Host "validate: demo holds=$($m.holds.Count) active=$active released-or-expired=$released (holds are transient; expiry is normal)"
    if ($problems.Count) { $problems | ForEach-Object { Write-Host "PROBLEM: $_" }; exit 1 }
    Write-Host "validate OK"; exit 0
}

$typeRows = Invoke-Sql @"
SELECT tt.ticket_type_id, tt.price_cents, tt.bundle_size, tt.quota - tt.issued_count - tt.reserved_count, e.name
FROM ticket_types tt JOIN events e ON e.event_id = tt.event_id
WHERE e.status='PUBLISHED' AND e.name NOT LIKE 'ZZ-%' AND e.ends_at > now() + interval '2 days'
  AND (e.sales_start_at IS NULL OR e.sales_start_at <= now()) AND (e.sales_end_at IS NULL OR e.sales_end_at > now() + interval '1 day')
  AND tt.quota - tt.issued_count - tt.reserved_count >= 12
ORDER BY e.starts_at, tt.id
"@
$types = @($typeRows | ForEach-Object { $p = ([string]$_).Split("|"); [pscustomobject]@{ id = $p[0]; price = [int64]$p[1]; bundle = [int]$p[2]; remaining = [int]$p[3]; event = $p[4] } })
$pick = @{
    ORDINARY = @($types | Where-Object { $_.price -gt 0 -and $_.bundle -eq 1 } | Select-Object -First 1)
    BUNDLE   = @($types | Where-Object { $_.price -gt 0 -and $_.bundle -gt 1 } | Select-Object -First 1)
    FREE     = @($types | Where-Object { $_.price -eq 0 -and $_.bundle -eq 1 } | Select-Object -First 1)
}
$free = @($buyers | Where-Object { (Held-By $_) -eq 0 })
if ($free.Count -lt 4) { throw "Not enough buyers without active holds ($($free.Count))" }
$plan = @(); $i = 0
foreach ($k in "ORDINARY", "BUNDLE", "FREE") {
    if ($pick[$k].Count -eq 0) { Write-Host "note: no usable $k ticket type in the catalog - scenario skipped"; continue }
    $plan += [pscustomobject]@{ kind = $k; buyer = $free[$i]; ticketTypeId = $pick[$k][0].id; quantity = 1; event = $pick[$k][0].event }; $i++
}
$capType = @(if ($IncludeCap) { @($types | Where-Object { $_.price -gt 0 -and $_.bundle -eq 1 -and $_.remaining -ge 12 } | Select-Object -Skip 1 -First 1) })
if ($IncludeCap -and $capType.Count -eq 0) { Write-Host "note: no second ordinary ticket type available for the cap scenario - skipped" }
elseif ($IncludeCap) { $plan += [pscustomobject]@{ kind = "CAP"; buyer = $free[$i]; ticketTypeId = $capType[0].id; quantity = 10; event = $capType[0].event } }

if ($Mode -eq "dry-run") {
    Write-Host "dry-run OK: $($plan.Count) demo scenarios (no writes). Holds last the normal server TTL (~10 minutes)."
    $plan | ForEach-Object { Write-Host ("  {0,-8} qty={1} type={2} event={3}" -f $_.kind, $_.quantity, $_.ticketTypeId, $_.event) }
    exit 0
}

# ---- apply: public API only ----
$tokens = @{}
function Get-Token([string]$email) {
    $pw = Get-LocalSetting "SEED_USER_PASSWORD"
    if (-not $pw) { throw "SEED_USER_PASSWORD is not set (environment or git-ignored .env)" }
    $body = [Text.Encoding]::UTF8.GetBytes((Json @{ email = $email; password = $pw }))
    for ($n = 0; $n -lt 6; $n++) {
        try { return (Invoke-RestMethod -Method Post -Uri "$IdentityUrl/api/user/login" -ContentType "application/json; charset=utf-8" -Body $body).accessToken }
        catch { if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode -eq 429) { Start-Sleep -Seconds (10 * ($n + 1)); continue }; throw }
    }
    throw "Login failed for $email"
}
function Reserve($s, [int]$qty) {
    if (-not $tokens.ContainsKey($s.buyer)) { $tokens[$s.buyer] = Get-Token $s.buyer }
    $body = [Text.Encoding]::UTF8.GetBytes((Json @{ quantity = $qty; holderName = $s.buyer.Split("@")[0]; holderEmail = $s.buyer }))
    try { return @{ status = 201; body = Invoke-RestMethod -Method Post -Uri "$TicketingUrl/api/ticket-types/$($s.ticketTypeId)/reservations" -Headers @{ Authorization = "Bearer $($tokens[$s.buyer])" } -ContentType "application/json; charset=utf-8" -Body $body } }
    catch { return @{ status = $(if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode } else { 0 }); body = $null } }
}
function Expires($b) { $t = @($b.tickets); if ($t.Count -and $t[0].PSObject.Properties["reservationExpiresAt"]) { return $t[0].reservationExpiresAt }; return $null }
$holds = @(); $notes = @()
foreach ($s in $plan) {
    if ($s.kind -eq "CAP") {
        for ($n = 0; $n -lt 5; $n++) {   # 5 x 2 tickets = the 10-ticket cap
            $r = Reserve $s 2; Start-Sleep -Milliseconds 6500
            if ($r.status -eq 201) { $holds += [pscustomobject]@{ kind = "CAP"; buyer = $s.buyer; reservationId = $r.body.reservationId; expiresAt = (Expires $r.body) } }
            else { $notes += "CAP hold $n refused with HTTP $($r.status)" }
        }
        $over = Reserve $s 1
        $notes += "CAP: the 11th ticket was refused with HTTP $($over.status) (expected 409)"
        if ($over.status -eq 201) { $holds += [pscustomobject]@{ kind = "CAP-UNEXPECTED"; buyer = $s.buyer; reservationId = $over.body.reservationId; expiresAt = (Expires $over.body) } }
        continue
    }
    $r = Reserve $s $s.quantity; Start-Sleep -Milliseconds 6500
    if ($r.status -eq 201) { $holds += [pscustomobject]@{ kind = $s.kind; buyer = $s.buyer; reservationId = $r.body.reservationId; expiresAt = (Expires $r.body) } }
    else { $notes += "$($s.kind) refused with HTTP $($r.status)" }
}
New-Item -ItemType Directory -Force -Path (Split-Path $ManifestPath) | Out-Null
$prior = @(); if (Test-Path $ManifestPath) { $prior = @((Get-Content -Raw -Encoding UTF8 $ManifestPath | ConvertFrom-Json).holds) }
([ordered]@{ note = "TRANSIENT demo holds created through the public reservation API; the server releases them after its normal TTL. No credentials stored."; holds = @($prior + $holds) } | ConvertTo-Json -Depth 5) | Set-Content -Encoding UTF8 $ManifestPath
Write-Host "apply: created $($holds.Count) hold(s); they expire naturally ~10 minutes after creation (expiresAt is never modified)."
$holds | ForEach-Object { Write-Host ("  {0,-8} {1} expires {2}" -f $_.kind, $_.reservationId, $_.expiresAt) }
$notes | ForEach-Object { Write-Host "note: $_" }
