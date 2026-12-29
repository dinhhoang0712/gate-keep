<#
 Local Hybrid - stop. Stops ONLY the processes recorded in %TEMP%\local-hybrid\state.json (and only while their command line still matches).
   .\scripts\local-hybrid\stop.ps1                        # stop processes, keep databases/topics/state (fast restart)
   .\scripts\local-hybrid\stop.ps1 -Teardown [-DryRun]    # also remove EVERYTHING this setup created: DBs, roles, Kafka topics/ACLs/groups, state
 Teardown refuses to drop any database/role whose COMMENT is not 'local-hybrid:<this instance>' and any topic that does not start with 'lh.'.
 It never prunes Docker, never touches volumes, never touches Dev databases/topics/groups.
#>
param([switch]$Teardown, [switch]$DryRun)
. (Join-Path $PSScriptRoot "lh.common.ps1")

if ($DryRun -and -not $Teardown) { Write-Output "dry-run: would stop recorded processes only"; (Get-State).processes | ForEach-Object { "{0} PID {1}" -f $_.name, $_.pid }; return }
if (-not $DryRun) { Stop-Recorded }
if (-not $Teardown) { return }

$st = Get-State; $s = if (Test-Path $SecretFile) { Get-Content $SecretFile -Raw | ConvertFrom-Json } else { $null }
if (-not $s) { Write-Output "no secrets/state file: nothing recorded as created by this setup"; return }
$cfg = Get-DotEnv; Assert-EnvNames $cfg @("KAFKA_ADMIN_PASSWORD"); Assert-Infra
$mine = "$($LH.Marker):$($s.instance)"
function Do-Or-Say([string]$what, [scriptblock]$act) { if ($DryRun) { Write-Output "PLAN $what" } else { & $act; Write-Output "done $what" } }

# databases and roles (databases first)
foreach ($d in @(@{ db = $LH.IdentityDb; role = $LH.IdentityDbRole }, @{ db = $LH.TicketingDb; role = $LH.TicketingDbRole })) {
    if ([bool](Invoke-Pg "SELECT 1 FROM pg_database WHERE datname='$($d.db)'")) {
        if ((Get-DbComment "database" $d.db) -ne $mine) { Write-Warning "database $($d.db) is not marked '$mine'; NOT dropping it" }
        else { Do-Or-Say "drop database $($d.db)" { Invoke-Pg "DROP DATABASE $($d.db) WITH (FORCE)" | Out-Null } }
    }
    if ([bool](Invoke-Pg "SELECT 1 FROM pg_roles WHERE rolname='$($d.role)'")) {
        if ((Get-DbComment "role" $d.role) -ne $mine) { Write-Warning "role $($d.role) is not marked '$mine'; NOT dropping it" }
        else { Do-Or-Say "drop role $($d.role)" { Invoke-Pg "DROP ROLE $($d.role)" | Out-Null } }
    }
}
# Kafka: topics with the exact prefix, the ACLs this setup added, consumer groups with the exact prefix
$all = @(Invoke-Kafka @("kafka-topics", "--list") $cfg | ForEach-Object { "$_".Trim() })
foreach ($t in @($all | Where-Object { $_.StartsWith($LH.TopicPrefix) })) { Do-Or-Say "delete topic $t" { Invoke-Kafka @("kafka-topics", "--delete", "--topic", $t) $cfg | Out-Null } }
$groups = @(Invoke-Kafka @("kafka-consumer-groups", "--list") $cfg | ForEach-Object { "$_".Trim() } | Where-Object { $_.StartsWith($LH.GroupPrefix) })
foreach ($g in $groups) { Do-Or-Say "delete consumer group $g" { Invoke-Kafka @("kafka-consumer-groups", "--delete", "--group", $g) $cfg | Out-Null } }
Do-Or-Say "remove ACLs on topic prefix $($LH.TopicPrefix) and group prefix $($LH.GroupPrefix)" {
    foreach ($u in $LH.KafkaTicketingUser, $LH.KafkaIdentityUser) {
        Invoke-Kafka @("kafka-acls", "--remove", "--force", "--allow-principal", "User:$u", "--topic", $LH.TopicPrefix, "--resource-pattern-type", "prefixed") $cfg | Out-Null }
    Invoke-Kafka @("kafka-acls", "--remove", "--force", "--allow-principal", "User:$($LH.KafkaTicketingUser)", "--group", $LH.GroupPrefix, "--resource-pattern-type", "prefixed") $cfg | Out-Null }
# local state (outside the repository)
if (-not $DryRun) { Remove-Item $StateDir -Recurse -Force; Write-Output "removed state $StateDir" }
else { Write-Output "PLAN remove $StateDir" }
Write-Output "not removed by design: .eml files in .local\dev-mail (git-ignored), objects any seed uploaded to the shared object-storage bucket (none by default)"
