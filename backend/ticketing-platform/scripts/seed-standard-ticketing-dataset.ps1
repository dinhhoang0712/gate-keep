param(
    # dry-run : reads roster/content/banners only; no network, no database writes.
    # validate: read-only comparison of the live Ticketing DB + object storage against the roster.
    # apply   : idempotently creates MISSING events/ticket types/banners (owning organizer, through the public API;
    #           ENDED events through guarded SQL because the API forbids past start dates). Existing rows are never
    #           deleted or truncated; preserved events are only enriched (description/venue/banner/category/ticket types).
    [ValidateSet("dry-run","validate","apply")]
    [string]$Mode = "dry-run",
    [string]$IdentityUrl = "http://localhost:8087",
    [string]$TicketingUrl = "http://localhost:8091"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
$OutputEncoding = New-Object System.Text.UTF8Encoding($false)
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..\..")).Path
$dsDir = Join-Path $repoRoot "docs\design\batch-03\standard-dataset-v2"
$bannerDir = Join-Path $dsDir "assets\banners"
$evidenceDir = Join-Path $repoRoot "docs\qa\ba-v2.1\remediation\BATCH-03\evidence\dataset"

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
    $sql | docker exec -i postgres-ticketing-platform psql -U postgres -d ticketing_platform -v ON_ERROR_STOP=1 -tA -F "|"
    if ($LASTEXITCODE -ne 0) { throw "psql failed" }
}
function Invoke-IdentitySql([string]$sql) {
    $sql | docker exec -i postgres-identity-service psql -U postgres -d identity_service -v ON_ERROR_STOP=1 -tA
}
function Q([string]$s) { "'" + $s.Replace("'", "''") + "'" }
function ToUtc([string]$iso) { [DateTimeOffset]::Parse($iso).UtcDateTime.ToString("yyyy-MM-ddTHH:mm:ssZ") }
function Json($o) { $o | ConvertTo-Json -Depth 8 -Compress }

# ---- load + sanity-check the roster -----------------------------------------------------------------------
$roster = Get-Content -Raw -Encoding UTF8 (Join-Path $dsDir "ticketing-roster.json") | ConvertFrom-Json
$content = Get-Content -Raw -Encoding UTF8 (Join-Path $dsDir "ticketing-content.json") | ConvertFrom-Json
$events = New-Object System.Collections.Generic.List[object]
foreach ($p in $roster.preservedEvents) {
    $c = $content.events.($p.preservedKey)
    $events.Add([pscustomobject]@{
        key = $p.preservedKey; preserved = $true; eventId = $p.eventId; name = $p.name; organizer = $p.organizerEmail
        category = if ($p.proposedCategoryCorrection) { $p.proposedCategoryCorrection } else { $p.category }
        lifecycle = $p.lifecycle; targetStatus = "PUBLISHED"; mode = "PRESERVED"
        venue = $c.venue; description = $c.description; startsAt = $null; endsAt = $null; salesStartAt = $null; salesEndAt = $null
        cancelReason = $null; types = @($p.proposedAdditions | ForEach-Object { [pscustomobject]@{ name = $_.name; priceCents = [int64]$_.priceVnd * 100; quota = [int]$_.quota; maxEntries = [int]$_.maxEntries; bundleSize = [int]$_.bundleSize; validFrom = $null; validUntil = $null } })
    })
}
foreach ($e in $roster.events) {
    $c = $content.events.($e.seedKey)
    $events.Add([pscustomobject]@{
        key = $e.seedKey; preserved = $false; eventId = $null; name = $e.name; organizer = $e.organizerEmail; category = $e.category
        lifecycle = $e.lifecycle; targetStatus = $e.targetStatus; mode = $e.createMode
        venue = $e.venue; description = $c.description; startsAt = ToUtc $e.startsAt; endsAt = ToUtc $e.endsAt
        salesStartAt = if ($e.salesStartAt) { ToUtc $e.salesStartAt } else { $null }; salesEndAt = if ($e.salesEndAt) { ToUtc $e.salesEndAt } else { $null }
        cancelReason = $e.cancelReason
        types = @($e.ticketTypes | ForEach-Object { [pscustomobject]@{ name = $_.name; priceCents = [int64]$_.priceCents; quota = [int]$_.quota; maxEntries = [int]$_.maxEntries; bundleSize = [int]$_.bundleSize; validFrom = ToUtc $_.validFrom; validUntil = ToUtc $_.validUntil } })
    })
}
if ($events.Count -ne 60) { throw "Roster must describe 60 events, found $($events.Count)" }
if (@($events | ForEach-Object { $_.organizer + "|" + $_.name } | Select-Object -Unique).Count -ne 60) { throw "Natural keys (organizer + name) are not unique" }
foreach ($e in $events) {
    if (-not $e.description -or $e.description.Length -lt 200) { throw "Missing/short description for $($e.key)" }
    if (-not (Test-Path (Join-Path $bannerDir "$($e.key).jpg"))) { throw "Missing banner file for $($e.key)" }
}
$expectedTypes = ($events | ForEach-Object { $_.types.Count } | Measure-Object -Sum).Sum
$expectedTypes += ($roster.preservedEvents | ForEach-Object { [int]$_.existingTicketTypes } | Measure-Object -Sum).Sum  # already in the DB
$expectedCats = $events | Group-Object category | Sort-Object Name

function Get-Token([string]$email) {
    # Same credential-group rule as the identity seed: accounts holding ADMIN use the ADMIN group password.
    $isAdmin = (Invoke-IdentitySql "SELECT count(*) FROM user_roles r JOIN users u ON u.id=r.user_id WHERE u.email=$(Q $email) AND r.role='ADMIN'") -eq "1"
    $group = if ($isAdmin) { "ADMIN" } else { "ORGANIZER" }
    $pw = Get-LocalSetting "SEED_${group}_PASSWORD"
    if (-not $pw) { throw "SEED_${group}_PASSWORD is not set (environment or git-ignored .env)" }
    $body = [Text.Encoding]::UTF8.GetBytes((Json @{ email = $email; password = $pw }))
    for ($i = 0; $i -lt 6; $i++) {
        try {
            $r = Invoke-RestMethod -Method Post -Uri "$IdentityUrl/api/user/login" -ContentType "application/json; charset=utf-8" -Body $body
            return $r.accessToken
        } catch {
            if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode -eq 429) { Start-Sleep -Seconds (10 * ($i + 1)); continue }
            throw "Login failed for an organizer account"
        }
    }
    throw "Login rate-limited"
}
$tokens = @{}
function Tok([string]$email) { if (-not $tokens.ContainsKey($email)) { $tokens[$email] = Get-Token $email }; $tokens[$email] }
function Api([string]$method, [string]$path, $payload, [string]$email) {
    $h = @{ Authorization = "Bearer $(Tok $email)" }
    $body = [Text.Encoding]::UTF8.GetBytes((Json $payload))
    try { Invoke-RestMethod -Method $method -Uri "$TicketingUrl$path" -Headers $h -ContentType "application/json; charset=utf-8" -Body $body }
    catch {
        $detail = ""
        if ($_.Exception.Response) { $detail = (New-Object IO.StreamReader($_.Exception.Response.GetResponseStream())).ReadToEnd() }
        throw "API $method $path failed: $detail"
    }
}
function Upload-Banner([string]$key, [string]$email) {
    $file = Join-Path $bannerDir "$key.jpg"
    $out = & curl.exe -s -S -X POST -H "Authorization: Bearer $(Tok $email)" -F "file=@$file;type=image/jpeg" "$TicketingUrl/api/manage/event-images"
    if ($LASTEXITCODE -ne 0) { throw "Banner upload failed for $key" }
    $r = $out | ConvertFrom-Json
    if (-not $r.url) { throw "Banner upload for $key returned no url" }
    return $r.url
}
function Find-Event($e) {
    if ($e.preserved) { $w = "event_id = '$($e.eventId)'" } else { $w = "organizer_id = $(Q $e.organizer) AND name = $(Q $e.name)" }
    $row = Invoke-Sql "SELECT event_id, status, COALESCE(banner_url,''), category, to_char(starts_at AT TIME ZONE 'UTC','YYYY-MM-DD') || 'T' || to_char(starts_at AT TIME ZONE 'UTC','HH24:MI:SS') || 'Z', to_char(ends_at AT TIME ZONE 'UTC','YYYY-MM-DD') || 'T' || to_char(ends_at AT TIME ZONE 'UTC','HH24:MI:SS') || 'Z' FROM events WHERE $w"
    if (-not $row) { return $null }
    $p = ([string]$row).Split("|")
    return [pscustomobject]@{ id = $p[0]; status = $p[1]; banner = $p[2]; category = $p[3]; startsAt = $p[4]; endsAt = $p[5] }
}
function Existing-Types([string]$eventId) {
    @(Invoke-Sql "SELECT name FROM ticket_types WHERE event_id = '$eventId'")
}

# ---- dry-run ----------------------------------------------------------------------------------------------
if ($Mode -eq "dry-run") {
    Write-Host "dry-run OK: $($events.Count) events, $expectedTypes ticket types, all banners + descriptions present"
    Write-Host ("categories: " + (($expectedCats | ForEach-Object { "$($_.Name)=$($_.Count)" }) -join " "))
    Write-Host ("lifecycle: " + (($events | Group-Object lifecycle | Sort-Object Name | ForEach-Object { "$($_.Name)=$($_.Count)" }) -join " "))
    exit 0
}

# ---- apply ------------------------------------------------------------------------------------------------
if ($Mode -eq "apply") {
    $created = 0; $enriched = 0; $typesAdded = 0; $skipped = 0
    foreach ($e in $events) {
        $row = Find-Event $e
        if (-not $row) {
            if ($e.preserved) { throw "Preserved event $($e.key) not found" }
            $banner = Upload-Banner $e.key $e.organizer
            if ($e.mode -eq "SQL_HISTORICAL") {
                $id = [guid]::NewGuid().ToString()
                $sql = "INSERT INTO events(event_id,name,venue,starts_at,ends_at,status,organizer_id,description,banner_url,category,sales_start_at,sales_end_at) VALUES ('$id',$(Q $e.name),$(Q $e.venue),'$($e.startsAt)','$($e.endsAt)','PUBLISHED',$(Q $e.organizer),$(Q $e.description),$(Q $banner),'$($e.category)','$($e.salesStartAt)','$($e.salesEndAt)');"
                foreach ($t in $e.types) {
                    $sql += "INSERT INTO ticket_types(event_id,name,price_cents,quota,valid_from,valid_until,max_entries,bundle_size) VALUES ('$id',$(Q $t.name),$($t.priceCents),$($t.quota),'$($t.validFrom)','$($t.validUntil)',$($t.maxEntries),$($t.bundleSize));"
                }
                Invoke-Sql "BEGIN; $sql COMMIT;" | Out-Null
                $typesAdded += $e.types.Count
            } else {
                $createStatus = if ($e.targetStatus -eq "DRAFT") { "DRAFT" } else { "PUBLISHED" }
                $req = @{ name = $e.name; venue = $e.venue; startsAt = $e.startsAt; endsAt = $e.endsAt; description = $e.description; bannerUrl = $banner; status = $createStatus; category = $e.category }
                if ($e.salesStartAt) { $req.salesStartAt = $e.salesStartAt; $req.salesEndAt = $e.salesEndAt }
                $ev = Api "Post" "/api/event" $req $e.organizer
                $id = if ($ev.eventId) { $ev.eventId } else { $ev.id }
                foreach ($t in $e.types) {
                    Api "Post" "/api/event/$id/ticket-types" @{ name = $t.name; priceCents = $t.priceCents; quota = $t.quota; validFrom = $t.validFrom; validUntil = $t.validUntil; maxEntries = $t.maxEntries; bundleSize = $t.bundleSize } $e.organizer | Out-Null
                    $typesAdded++
                }
                if ($e.targetStatus -eq "CANCELLED") {
                    Api "Patch" "/api/event/$id" @{ status = "CANCELLED"; cancelReason = $e.cancelReason } $e.organizer | Out-Null
                }
            }
            $created++
            Write-Host "created  $($e.key)"
            continue
        }
        # existing row: only enrich, never replace
        if ($e.preserved) {
            # No-op detection: only PATCH what actually differs (a repeated apply must not touch the row).
            $same = (Invoke-Sql "SELECT count(*) FROM events WHERE event_id='$($row.id)' AND description IS NOT DISTINCT FROM $(Q $e.description) AND venue IS NOT DISTINCT FROM $(Q $e.venue) AND category=$(Q $e.category)") -eq "1"
            $patch = @{}
            if (-not $same) { $patch.description = $e.description; $patch.venue = $e.venue; $patch.category = $e.category }
            if (-not $row.banner) { $patch.bannerUrl = Upload-Banner $e.key $e.organizer }
            if ($patch.Count -gt 0) { Api "Patch" "/api/event/$($row.id)" $patch $e.organizer | Out-Null }
            $have = Existing-Types $row.id
            foreach ($t in $e.types) {
                if (@($have | Where-Object { $_ -eq $t.name }).Count -eq 0) {
                    Api "Post" "/api/event/$($row.id)/ticket-types" @{ name = $t.name; priceCents = $t.priceCents; quota = $t.quota; validFrom = $row.startsAt; validUntil = $row.endsAt; maxEntries = $t.maxEntries; bundleSize = $t.bundleSize } $e.organizer | Out-Null
                    $typesAdded++
                }
            }
            if ($patch.Count -gt 0) { $enriched++; Write-Host "enriched $($e.key)" } else { $skipped++ }
        } else {
            if (-not $row.banner) {
                $b = Upload-Banner $e.key $e.organizer
                if ($e.mode -eq "SQL_HISTORICAL") { Invoke-Sql "UPDATE events SET banner_url=$(Q $b) WHERE event_id='$($row.id)' AND banner_url IS NULL;" | Out-Null }
                else { Api "Patch" "/api/event/$($row.id)" @{ bannerUrl = $b } $e.organizer | Out-Null }
                $enriched++; Write-Host "banner   $($e.key)"
            } else { $skipped++ }
        }
    }
    Write-Host "apply done: created=$created enriched=$enriched typesAdded=$typesAdded unchanged=$skipped"
}

# ---- validate (also runs after apply) ---------------------------------------------------------------------
$fail = New-Object System.Collections.Generic.List[string]
function Check([string]$name, $actual, $expected) {
    if ("$actual" -ne "$expected") { $fail.Add("$name expected=$expected actual=$actual"); Write-Host "FAIL $name expected=$expected actual=$actual" }
    else { Write-Host "ok   $name = $actual" }
}
Check "events total" (Invoke-Sql "SELECT count(*) FROM events") 60
Check "ticket types total" (Invoke-Sql "SELECT count(*) FROM ticket_types") $expectedTypes
foreach ($g in $expectedCats) { Check "category $($g.Name)" (Invoke-Sql "SELECT count(*) FROM events WHERE category='$($g.Name)'") $g.Count }
Check "published eligible" (Invoke-Sql "SELECT count(*) FROM events WHERE status='PUBLISHED' AND ends_at > now()") 30
Check "draft" (Invoke-Sql "SELECT count(*) FROM events WHERE status='DRAFT'") 12
Check "ended" (Invoke-Sql "SELECT count(*) FROM events WHERE status='PUBLISHED' AND ends_at <= now()") 12
Check "cancelled" (Invoke-Sql "SELECT count(*) FROM events WHERE status='CANCELLED'") 6
Check "cancel metadata complete" (Invoke-Sql "SELECT count(*) FROM events WHERE status='CANCELLED' AND (cancel_reason IS NULL OR cancelled_at IS NULL)") 0
Check "placeholder/lorem names" (Invoke-Sql "SELECT count(*) FROM events WHERE name ~* '(lorem|test event|placeholder|sample)' OR description ~* 'lorem ipsum'") 0
Check "inventory over quota" (Invoke-Sql "SELECT count(*) FROM ticket_types WHERE issued_count + reserved_count > quota") 0
Check "baseline payments kept (>=10)" ([int](Invoke-Sql "SELECT count(*) FROM payment_requests") -ge 10) $true
Check "baseline tickets kept (>=29)" ([int](Invoke-Sql "SELECT count(*) FROM tickets") -ge 29) $true
Check "identity accounts" (Invoke-IdentitySql "SELECT count(*) FROM users") 120

# Source inventory: the incoming file chosen for each event (assets/banner-map.tsv). The tool is classified from the
# file name pattern only and the confidence is recorded; nothing is attributed to a tool the file name does not show.
$srcFile = @{}; $srcTool = @{}; $srcConfidence = @{}; $srcSha = @{}
foreach ($l in (Get-Content -Encoding UTF8 (Join-Path $dsDir "assets\banner-map.tsv"))) {
    if (-not $l -or $l.StartsWith("#")) { continue }
    $p = $l.Split("`t")
    $srcFile[$p[0]] = $p[1]
    $incoming = Join-Path $dsDir ("assets\incoming\" + $p[1])
    $srcSha[$p[0]] = if (Test-Path -LiteralPath $incoming) { ([BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash([IO.File]::ReadAllBytes($incoming))) -replace "-", "").ToLowerInvariant() } else { "UNAVAILABLE: the source file is no longer present in the working tree (assets/incoming was removed after ingestion; not by this agent)" }
    if ($p[1] -like "Gemini_Generated_Image_*") { $srcTool[$p[0]] = "AI-generated image (Google Gemini)"; $srcConfidence[$p[0]] = "file name pattern 'Gemini_Generated_Image_*'" }
    elseif ($p[1] -like "*ChatGPT*") { $srcTool[$p[0]] = "AI-generated image (ChatGPT image generation)"; $srcConfidence[$p[0]] = "file name contains 'ChatGPT'" }
    else { $srcTool[$p[0]] = "AI-generated image, generation tool NOT recorded in the file name (title-style download name)"; $srcConfidence[$p[0]] = "inferred only; Project Owner to confirm the tool" }
}
$manifest = New-Object System.Collections.Generic.List[object]
Add-Type -AssemblyName System.Drawing
$ownerBad = 0; $imgBad = 0
foreach ($e in $events) {
    $row = Find-Event $e
    if (-not $row) { $fail.Add("missing event $($e.key)"); continue }
    if ((Invoke-Sql "SELECT count(*) FROM events WHERE event_id='$($row.id)' AND organizer_id=$(Q $e.organizer)") -ne "1") { $ownerBad++ }
    if ($row.banner -notmatch '^/api/event-images/([0-9a-f-]{36})$') { $imgBad++; $fail.Add("banner url missing for $($e.key)"); continue }
    $imageId = $Matches[1]
    $meta = Invoke-Sql "SELECT status, bucket, object_key, thumbnail_object_key, size_bytes, thumbnail_size_bytes, sha256, thumbnail_sha256 FROM event_images WHERE image_id='$imageId'"
    $m = ([string]$meta).Split("|")
    if ($m[0] -ne "READY" -or -not $m[2] -or -not $m[3]) { $imgBad++; $fail.Add("image metadata not READY for $($e.key)"); continue }
    foreach ($variant in @("banner", "thumbnail")) {
        $r = Invoke-WebRequest -UseBasicParsing -Uri "$TicketingUrl$($row.banner)?variant=$variant"
        $sha = ([BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash($r.Content)) -replace "-", "").ToLowerInvariant()
        $expectSha = if ($variant -eq "banner") { $m[6] } else { $m[7] }
        if ($r.StatusCode -ne 200 -or $r.Headers["Content-Type"] -ne "image/jpeg" -or $sha -ne $expectSha) { $imgBad++; $fail.Add("$variant mismatch for $($e.key)") }
    }
    $srcPath = Join-Path $bannerDir "$($e.key).jpg"
    $img = [System.Drawing.Image]::FromFile($srcPath); $w = $img.Width; $h = $img.Height; $img.Dispose()
    $manifest.Add([ordered]@{
        seedKey = $e.key; eventName = $e.name; sourceFile = "$($e.key).jpg"
        sourceFilename = $srcFile[$e.key]; sourceType = "AI-generated (not procedural, not stock photography)"; generationTool = $srcTool[$e.key]; toolEvidence = $srcConfidence[$e.key]
        sourceSha256 = $srcSha[$e.key]
        generationHistory = "not recorded in the repository (prompt text for the intended scene is in image-prompts.tsv; the exact prompt/session used per image is not proven)"
        usageTermsReference = "terms of the generation tool named above - Project Owner to confirm"; permissionConfirmation = "CONFIRMED_BY_PROJECT_OWNER"; permissionConfirmationNote = "Project Owner confirmed in the BATCH-03 finalization session that they hold the right to use this image in the project. No timestamp or signature recorded."
        attribution = "none required"; dimensions = "${w}x${h}"; contentType = "image/jpeg"
        sha256 = ([BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash([IO.File]::ReadAllBytes($srcPath))) -replace "-", "").ToLowerInvariant()
        storedBucket = $m[1]; storedObjectKey = $m[2]; storedThumbnailKey = $m[3]; storedSizeBytes = [int64]$m[4]; storedThumbnailSizeBytes = [int64]$m[5]
        storedSha256 = $m[6]; storedThumbnailSha256 = $m[7]
    })
}
Check "ownership mismatches" $ownerBad 0
Check "image problems" $imgBad 0
Check "banners with READY objects" $manifest.Count 60
Check "thumbnails" $manifest.Count 60
Check "distinct banner checksums" (@($manifest | ForEach-Object { $_.sha256 } | Select-Object -Unique).Count) 60

if (-not (Test-Path $evidenceDir)) { New-Item -ItemType Directory -Force -Path $evidenceDir | Out-Null }
$manifest | ConvertTo-Json -Depth 5 | Set-Content -Encoding UTF8 (Join-Path $evidenceDir "asset-manifest.json")
Write-Host "manifest written: $($manifest.Count) assets"
if ($fail.Count -gt 0) { Write-Host "VALIDATION FAILED ($($fail.Count))"; exit 1 }
Write-Host "VALIDATION OK"
