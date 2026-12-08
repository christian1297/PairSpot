# Builds (in a source checkout), reinstalls PairSpot and starts the daemon.
# In the release package there is nothing to build: the APKs in dist\ are installed.
# Because of the throwaway key every update is a fresh install: settings are lost.
# The optional Starter (SPEC 2.8) is offered; it must be reinstalled with every update because it
# only accepts a PairSpot signed with its own key. -Starter / -NoStarter answer the question ahead.
param([switch]$SkipBuild, [switch]$Starter, [switch]$NoStarter)

. "$PSScriptRoot\common.ps1"

$isSourceCheckout = Test-Path (Join-Path $PairSpot.Root 'gradlew.bat')
if ($isSourceCheckout -and -not $SkipBuild) {
    & "$PSScriptRoot\build.ps1"
    if ($LASTEXITCODE -ne 0) { exit 1 }
}

$dist = Join-Path $PairSpot.Root 'dist'
$apk = Get-DistApk $dist
if (-not $apk) { Stop-WithError 'No APK found in dist\. Run build.cmd (source) or unpack the release package again.' }
Assert-ApkChecksum $apk
$starterApk = Get-DistApk $dist -Starter
# Only a Starter of the same build fits (same throwaway key); a leftover of another version is ignored.
$version = $apk.BaseName -replace '^pairspot-', ''
if ($starterApk -and $starterApk.BaseName -ne "pairspot-starter-$version") {
    Write-Attention "$($starterApk.Name) does not belong to $($apk.Name) and is ignored."
    $starterApk = $null
}
if ($starterApk) { Assert-ApkChecksum $starterApk }

function Test-Installed([string]$Package) { "$(Invoke-Adb shell pm path $Package)" -match 'package:' }

Assert-Device

# Starter: ask before anything changes on the phone.
$starterInstalled = Test-Installed $PairSpot.StarterPackage
$installStarter = $false
if ($Starter) {
    $installStarter = $true
} elseif (-not $NoStarter -and $starterApk) {
    if ($starterInstalled) {
        Write-Step 'The Starter is installed. It has to be reinstalled with PairSpot and paired again afterwards.'
        $answer = Read-YesNo 'Reinstall the Starter?' $true
        $installStarter = ($answer -ne $false)
    } else {
        Write-Step 'Optional: the Starter starts the service on the phone without a PC (see README).'
        $installStarter = (Read-YesNo 'Install the Starter too?' $false) -eq $true
    }
}
if ($installStarter -and -not $starterApk) { Stop-WithError 'No Starter APK found in dist\.' }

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

# The service first: a problem with the optional Starter must not leave PairSpot without it.
Start-PairSpotDaemon

# Optional Starter. Failures are reported but do not fail the installation.
function Install-Starter {
    if ($starterInstalled) {
        Write-Step 'Uninstalling previous Starter (different throwaway key)'
        $result = Invoke-Adb uninstall $PairSpot.StarterPackage
        if ("$result" -notmatch 'Success') {
            Write-Attention "Starter not uninstalled: $result $($script:AdbErrors -join ' ')"
            return
        }
        Write-Ok 'uninstalled'
    }
    Write-Step "Installing $($starterApk.Name)"
    $result = Invoke-Adb install $starterApk.FullName
    if ("$result" -notmatch 'Success') {
        Write-Attention "Starter not installed: $result $($script:AdbErrors -join ' ')"
        return
    }
    Write-Ok 'installed. Open the Starter on the phone and pair it once.'
    if ($starterInstalled) {
        Write-Note 'In Developer options > Wireless debugging, remove the old "pairspot-starter@phone" entry.'
    }
}
if ($installStarter) {
    Install-Starter
} elseif ($starterInstalled) {
    Write-Attention 'The installed Starter does not accept this PairSpot (different key). Run install.cmd -Starter or uninstall it.'
}
