<#
 Local Hybrid - status. Read-only: processes, ports, health, marker comments. Never prints secrets.
#>
. (Join-Path $PSScriptRoot "lh.common.ps1")
$st = Get-State
if (-not $st) { Write-Output "no local-hybrid state (not started)"; }
else { @($st.processes) | ForEach-Object { "{0,-10} PID {1,-7} alive={2}" -f $_.name, $_.pid, [bool](Get-Process -Id $_.pid -ErrorAction SilentlyContinue) } }
foreach ($k in $LH.Ports.Keys) { "{0,-10} port {1} listening={2}" -f $k, $LH.Ports[$k], (-not (Test-PortFree $LH.Ports[$k])) }
foreach ($u in @(@("identity", "http://127.0.0.1:$($LH.Ports.identity)/actuator/health"), @("ticketing", "http://127.0.0.1:$($LH.Ports.ticketing)/actuator/health"), @("web", $WebOrigin))) {
    try { $r = Invoke-WebRequest $u[1] -UseBasicParsing -TimeoutSec 3; "{0,-10} HTTP {1}" -f $u[0], $r.StatusCode } catch { "{0,-10} unreachable" -f $u[0] }
}
if ((Test-ContainerRunning $LH.PostgresContainer) -and (Test-Path $SecretFile)) {
    foreach ($d in $LH.IdentityDb, $LH.TicketingDb) { "{0,-24} marker={1}" -f $d, (Get-DbComment "database" $d) }
}
