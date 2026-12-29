<#
 Local Hybrid - seed demo accounts (ADMIN, ORGANIZER, USER) and demo events into the ISOLATED local stack through its public APIs.
   .\scripts\local-hybrid\seed.ps1 -Mode dry-run|apply|validate
 apply: register organizer.lh@example.test / user.lh@example.test, grant ORGANIZER via the admin API, mark their e-mail verified IN THE ISOLATED
 identity database only (guarded: database name must end in _lh and carry the local-hybrid marker), then create 3 published events with ticket types
 as the organizer. ADMIN is the dev-seed administrator (admin@ticketing.local) that identity's db/dev-seed migration creates in the isolated DB.
 Passwords: SEED_ORGANIZER_PASSWORD / SEED_USER_PASSWORD from the ignored .env (ADMIN: SEED_ADMIN_PASSWORD if set, else the public dev-seed value).
 The existing v3..v9 dataset scripts are NOT used by default: v3-v7 talk to Dev containers, and v8/v9 keep a tracked journal under docs/qa (see the design doc).
#>
param([ValidateSet("dry-run", "apply", "validate")][string]$Mode = "dry-run")
. (Join-Path $PSScriptRoot "lh.common.ps1")
$js = Join-Path $PSScriptRoot "seed-demo.mjs"
$env:LH_WEB = $WebOrigin
if ($Mode -eq "dry-run") { & node $js dry-run; return }

$cfg = Get-DotEnv
Assert-EnvNames $cfg @("SEED_ORGANIZER_PASSWORD", "SEED_USER_PASSWORD")
$env:SEED_ORGANIZER_PASSWORD = $cfg["SEED_ORGANIZER_PASSWORD"]; $env:SEED_USER_PASSWORD = $cfg["SEED_USER_PASSWORD"]
if ($cfg.ContainsKey("SEED_ADMIN_PASSWORD")) { $env:SEED_ADMIN_PASSWORD = $cfg["SEED_ADMIN_PASSWORD"] }
if (Test-PortFree $LH.Ports.web) { throw "local stack is not running on $WebOrigin (run start.ps1 first)" }

if ($Mode -eq "validate") { & node $js validate; exit $LASTEXITCODE }

# apply
& node $js accounts; if ($LASTEXITCODE) { throw "account seeding failed" }
Assert-Infra; $s = Get-Secrets
if ((Get-DbComment "database" $LH.IdentityDb) -ne "$($LH.Marker):$($s.instance)") { throw "identity DB is not the one created by this setup; refusing to touch it" }
Invoke-Pg "UPDATE users SET email_verified = true WHERE email IN ('organizer.lh@example.test','user.lh@example.test')" $LH.IdentityDb | Out-Null
Write-Output "e-mail marked verified in $($LH.IdentityDb) for the two seeded accounts"
& node $js events; if ($LASTEXITCODE) { throw "event seeding failed" }
& node $js validate; exit $LASTEXITCODE
