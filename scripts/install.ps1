# Builds (in a source checkout), reinstalls PairSpot and starts the daemon.
# In the release package there is nothing to build: the APK in dist\ is installed.
# Because of the throwaway key every update is a fresh install: settings are lost.
param([switch]$SkipBuild)

. "$PSScriptRoot\common.ps1"

$isSourceCheckout = Test-Path (Join-Path $PairSpot.Root 'gradlew.bat')
if ($isSourceCheckout -and -not $SkipBuild) {
    & "$PSScriptRoot\build.ps1"
    if ($LASTEXITCODE -ne 0) { exit 1 }
}

$dist = Join-Path $PairSpot.Root 'dist'
$apk = Get-ChildItem $dist -Filter 'pairspot-*.apk' -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $apk) { Stop-WithError 'No APK found in dist\. Run build.cmd (source) or unpack the release package again.' }

# Release package: the APK must match the published checksum (damaged or swapped download).
$sums = Join-Path $dist 'SHA256SUMS'
if (Test-Path $sums) {
    $expected = $null
    foreach ($line in Get-Content $sums) {
        if ($line -match "^([0-9a-fA-F]{64})\s+\*?$([regex]::Escape($apk.Name))\s*$") { $expected = $Matches[1].ToLowerInvariant() }
    }
    $actual = (Get-FileHash $apk.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    if (-not $expected -or $actual -ne $expected) { Stop-WithError "$($apk.Name) does not match SHA256SUMS. Download the release again." }
    Write-Ok "Checksum of $($apk.Name) verified"
}

Assert-Device
Stop-PairSpotDaemon

if (Get-InstalledApkPath) {
    Write-Step 'Uninstalling previous version (different throwaway key)'
    $result = Invoke-Adb uninstall $PairSpot.Package
    if ("$result" -notmatch 'Success') { Stop-WithError "Uninstall failed: $result $($script:AdbErrors -join ' ')" }
    Write-Ok 'uninstalled'
}

Write-Step "Installing $($apk.Name)"
Write-Note 'If the phone shows a Play Protect prompt: confirm it there.'
$result = Invoke-Adb install $apk.FullName
if ("$result" -notmatch 'Success') { Stop-WithError "Installation failed: $result $($script:AdbErrors -join ' ')" }
Write-Ok 'installed'
# Remember exactly this APK: start-daemon only starts the daemon from it (see common.ps1).
(Get-FileHash $apk.FullName -Algorithm SHA256).Hash.ToLowerInvariant() | Set-Content $InstalledHashFile -Encoding ascii

Start-PairSpotDaemon
