param(
    # dry-run: no database/API access beyond reading the roster. validate: read-only DB comparison + manifest.
    # apply: create MISSING accounts only (never touches existing accounts or passwords).
    # init-credentials: explicit dev-only one-time password (re)initialization of the managed accounts.
    [ValidateSet("dry-run","validate","apply","init-credentials")]
    [string]$Mode = "dry-run",
    [string]$IdentityUrl = "http://localhost:8087"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..\..")).Path
$preservedAdmin = "admin@ticketing.local"

# Secrets come from the process environment, falling back to the git-ignored root .env. Never printed.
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
function Invoke-IdentitySql([string]$sql) {
    $sql | docker exec -i postgres-identity-service psql -U postgres -d identity_service -v ON_ERROR_STOP=1 -tA
}
function Get-CredentialGroup($roles) {
    if ($roles -contains "ADMIN") { return "ADMIN" }
    if ($roles -contains "ORGANIZER") { return "ORGANIZER" }
    return "USER"
}

# Names/emails follow the approved conventions (ADMIN firstname.lastname@reliableticket.local,
# USER fullname@mail.local, ORGANIZER firstname.lastname@<organization>.local; domain precedence
# ADMIN > ORGANIZER > USER is a naming rule, not a role hierarchy). They are fixed in the roster so
# re-running never creates differently named duplicates.
$accounts = New-Object 'System.Collections.Generic.List[object]'
foreach ($entry in (Get-Content -Raw -Encoding UTF8 (Join-Path $PSScriptRoot "standard-dataset-roster.json") | ConvertFrom-Json)) {
    $accounts.Add([pscustomobject]@{
        fullName = $entry.fullName; email = $entry.email; roleSet = $entry.roleSet
        roles = @($entry.roles); status = $entry.status; emailVerified = [bool]$entry.emailVerified
    }) | Out-Null
}
if ($accounts.Count -ne 119) { throw "Roster has $($accounts.Count) accounts; expected 119 plus the preserved administrator" }
if (@($accounts.email | ForEach-Object { $_.ToLowerInvariant() } | Select-Object -Unique).Count -ne 119) { throw "Roster emails are not unique" }
if ($accounts.email -contains $preservedAdmin) { throw "Roster must not contain the preserved administrator" }

function Get-DbManaged {
    $emails = ($accounts | ForEach-Object { "'" + $_.email.Replace("'","''") + "'" }) -join ","
    $rows = Invoke-IdentitySql ("SELECT u.email||'|'||u.status||'|'||u.email_verified||'|'||COALESCE((SELECT string_agg(role,',' ORDER BY role) FROM user_roles r WHERE r.user_id=u.id),'') FROM users u WHERE u.email IN ($emails) ORDER BY 1")
    $map = @{}
    foreach ($r in @($rows)) { if ($r) { $p = $r -split "\|"; $map[$p[0]] = @{ status=$p[1]; verified=($p[2] -eq "true"); roles=$p[3] } } }
    return $map
}
function Compare-DbToRoster($map) {
    $problems = @()
    foreach ($a in $accounts) {
        if (-not $map.ContainsKey($a.email)) { $problems += "missing: $($a.email)"; continue }
        $d = $map[$a.email]
        $expectedRoles = ($a.roles | Sort-Object) -join ","
        if ($d.status -ne $a.status -or $d.verified -ne $a.emailVerified -or $d.roles -ne $expectedRoles) {
            $problems += "mismatch: $($a.email)"
        }
    }
    return $problems
}

$manifest = [ordered]@{
    dataset = "BATCH-02-Standard-Identity"
    preservedAdministrator = $preservedAdmin
    targetManagedAccounts = 120
    targetSyntheticAccounts = 119
    targetStatus = [ordered]@{ ACTIVE=108; LOCKED=12 }
    targetEmailVerified = [ordered]@{ VERIFIED=98; UNVERIFIED=22 }
    credentialGroups = "ADMIN > ORGANIZER > USER (SEED_<GROUP>_PASSWORD; values never recorded)"
    accounts = $accounts
    scenarioMapping = [ordered]@{
        roleMutationActor = $preservedAdmin
        roleMutationTarget = ($accounts | Where-Object roleSet -eq "USER" | Select-Object -First 1).email
        accountLockTarget = ($accounts | Where-Object status -eq "LOCKED" | Select-Object -First 1).email
        unverifiedBuyer = ($accounts | Where-Object { -not $_.emailVerified -and $_.roles -contains "USER" } | Select-Object -First 1).email
        verifiedBuyer = ($accounts | Where-Object { $_.emailVerified -and $_.roles -contains "USER" -and $_.status -eq "ACTIVE" } | Select-Object -First 1).email
        lockedAccount = ($accounts | Where-Object status -eq "LOCKED" | Select-Object -First 1).email
        organizerOwner = ($accounts | Where-Object { $_.roleSet -eq "ORGANIZER" } | Select-Object -First 1).email
        refreshRotationAccount = ($accounts | Where-Object { $_.status -eq "ACTIVE" -and $_.emailVerified -and $_.roleSet -eq "USER" } | Select-Object -Skip 1 -First 1).email
        logoutRaceAccount = ($accounts | Where-Object { $_.status -eq "ACTIVE" -and $_.emailVerified -and $_.roleSet -eq "USER" } | Select-Object -Skip 2 -First 1).email
        passwordResetAccount = ($accounts | Where-Object { $_.status -eq "ACTIVE" -and $_.emailVerified -and $_.roleSet -eq "USER" } | Select-Object -Skip 3 -First 1).email
    }
}

if ($Mode -eq "dry-run") {
    Write-Output "Dry-run PASS: roster valid (119 synthetic + preserved administrator = 120). No database or API access performed."
    $accounts | Group-Object roleSet | ForEach-Object { "{0,-22} {1}" -f $_.Name, $_.Count }
    exit 0
}

$map = Get-DbManaged
$problems = @(Compare-DbToRoster $map)

if ($Mode -eq "validate") {
    $total = (Invoke-IdentitySql "SELECT count(*) FROM users").Trim()
    $manifest.capturedAt = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")
    $outputDir = Join-Path $repoRoot ".local\standard-dataset"
    New-Item -ItemType Directory -Force -Path $outputDir | Out-Null
    $manifest | ConvertTo-Json -Depth 8 | Set-Content -Encoding UTF8 (Join-Path $outputDir "identity-manifest.json")
    Copy-Item (Join-Path $PSScriptRoot "standard-dataset-roster.json") (Join-Path $outputDir "roster.json") -Force
    Write-Output "Managed accounts in DB: $($map.Count)/119 (+ admin); users total: $total; problems: $($problems.Count)"
    $problems | ForEach-Object { Write-Output "  $_" }
    if ($problems.Count -gt 0) { exit 1 }
    exit 0
}

if ($Mode -eq "init-credentials") {
    # Explicit, development-only, one-time operation. Refuses to run unless every managed account exists
    # exactly as the roster describes (ownership check) and the preserved administrator is outside the set.
    if ($problems.Count -gt 0) { $problems | ForEach-Object { Write-Output $_ }; throw "Managed account set does not match the roster; refusing to reset credentials" }
    foreach ($g in "USER","ORGANIZER","ADMIN") {
        if (-not (Get-LocalSetting "SEED_${g}_PASSWORD")) { throw "SEED_${g}_PASSWORD is not configured (process environment or ignored .env)" }
        [Environment]::SetEnvironmentVariable("SEED_${g}_PASSWORD", (Get-LocalSetting "SEED_${g}_PASSWORD"), "Process")
    }
    $identityDir = Join-Path $PSScriptRoot ".."
    $cpFile = Join-Path $identityDir "target\seed-classpath.txt"
    Push-Location $identityDir
    try {
        if (-not (Test-Path (Join-Path $identityDir "target\classes\com\ticketing\identity\config\SecurityConfig.class"))) { & .\mvnw.cmd -B -ntp -q compile | Out-Null }
        & .\mvnw.cmd -B -ntp -q dependency:build-classpath "-Dmdep.outputFile=$cpFile" | Out-Null
        $cp = "target\classes;" + (Get-Content -Raw $cpFile).Trim()
        $input = ($accounts | ForEach-Object { "$($_.email)`t$(Get-CredentialGroup $_.roles)" }) -join "`n"
        $updates = $input | & java -cp $cp (Join-Path $PSScriptRoot "SeedPasswordHasher.java")
        if ($LASTEXITCODE -ne 0) { throw "Password hasher failed" }
    } finally { Pop-Location }
    if (@($updates).Count -ne 119) { throw "Expected 119 updates, produced $(@($updates).Count)" }
    $emails = ($accounts | ForEach-Object { "'" + $_.email.Replace("'","''") + "'" }) -join ","
    $sql = "BEGIN;`n" + ($updates -join "`n") + "`nUPDATE refresh_tokens SET revoked_at=now() WHERE revoked_at IS NULL AND user_id IN (SELECT id FROM users WHERE email IN ($emails));`nCOMMIT;"
    Invoke-IdentitySql $sql | Out-Null
    Write-Output "Credentials initialized for 119 managed accounts; refresh sessions revoked; '$preservedAdmin' untouched."
    exit 0
}

# apply: create only the accounts that do not exist yet; existing accounts (and their passwords,
# status, roles, verification) are never modified by an ordinary run.
$missing = @($accounts | Where-Object { -not $map.ContainsKey($_.email) })
if ($missing.Count -eq 0) { Write-Output "Apply: nothing to do (created=0 existing=119)"; exit 0 }
$adminPassword = Get-LocalSetting "SEED_ADMIN_PASSWORD"
$adminSeedPassword = Get-LocalSetting "IDENTITY_ADMIN_PASSWORD"
if (-not $adminSeedPassword) { throw "IDENTITY_ADMIN_PASSWORD is required to create missing accounts (preserved administrator credential)" }
$login = Invoke-RestMethod -Method Post -Uri "$IdentityUrl/api/user/login" -ContentType "application/json" -Body (@{ email=$preservedAdmin; password=$adminSeedPassword } | ConvertTo-Json -Compress)
$headers = @{ Authorization = "Bearer $($login.accessToken)" }
$created = 0
foreach ($account in $missing) {
    $group = Get-CredentialGroup $account.roles
    $pw = Get-LocalSetting "SEED_${group}_PASSWORD"
    if (-not $pw) { throw "SEED_${group}_PASSWORD is not configured" }
    $profile = Invoke-RestMethod -Method Post -Uri "$IdentityUrl/api/user/register" -ContentType "application/json" -Body (@{ email=$account.email; password=$pw; fullName=$account.fullName } | ConvertTo-Json -Compress)
    $created++
    Start-Sleep -Milliseconds 12500   # registration rate limit
    $id = (Invoke-IdentitySql ("SELECT id FROM users WHERE email='" + $account.email.Replace("'","''") + "'")).Trim()
    Invoke-RestMethod -Method Patch -Uri "$IdentityUrl/api/user/admin/users/$id/roles" -Headers $headers -ContentType "application/json" -Body (@{ roles=@($account.roles) } | ConvertTo-Json -Compress) | Out-Null
    if ($account.status -eq "LOCKED") {
        Invoke-RestMethod -Method Patch -Uri "$IdentityUrl/api/user/admin/users/$id/status" -Headers $headers -ContentType "application/json" -Body (@{ status="LOCKED" } | ConvertTo-Json -Compress) | Out-Null
    }
    $v = if ($account.emailVerified) { "TRUE" } else { "FALSE" }
    Invoke-IdentitySql ("UPDATE users SET email_verified=$v WHERE email='" + $account.email.Replace("'","''") + "'") | Out-Null
}
Write-Output "Apply complete: created=$created existing=$(119 - $created)"
