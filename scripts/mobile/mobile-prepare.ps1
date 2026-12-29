<#
 Runs mobile-prepare.mjs with the ADMIN credential entered at a HIDDEN prompt. The password is never typed in chat, never put on a
 command line, never written to a file or the shell history; it lives only in this process's environment until the script ends.
   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\mobile\mobile-prepare.ps1 apply --owner-authorized
   ... mobile-prepare.ps1 validate | status | cleanup --owner-authorized | admin expire iphone-safari
 (`sheet` and the dry-run need no credential.)
#>
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$needsLogin = -not ($args.Count -eq 0 -or $args[0] -in @('sheet', 'dry-run'))
if ($needsLogin) {
    $email = Read-Host "ADMIN e-mail of the target stack (Enter = admin@ticketing.local)"
    if (-not $email) { $email = "admin@ticketing.local" }
    $secure = Read-Host "ADMIN password (hidden; not stored)" -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try {
        $env:MV_ADMIN_EMAIL = $email
        $env:MV_ADMIN_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
        & node (Join-Path $PSScriptRoot "mobile-prepare.mjs") @args
        $code = $LASTEXITCODE
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
        Remove-Item Env:\MV_ADMIN_PASSWORD, Env:\MV_ADMIN_EMAIL -ErrorAction SilentlyContinue
    }
    exit $code
}
& node (Join-Path $PSScriptRoot "mobile-prepare.mjs") @args
exit $LASTEXITCODE
