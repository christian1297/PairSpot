# Shared functions of the PairSpot scripts (loaded via dot-sourcing).
Set-StrictMode -Version 2.0

$PairSpot = @{
    Package     = 'io.github.christian1297.pairspot'
    DaemonClass = 'io.github.christian1297.pairspot.daemon.Main'
    NiceName    = 'pairspotd'
    LogTag      = 'PairSpotD'
    Root        = (Split-Path -Parent $PSScriptRoot)
}

function Write-Step([string]$Text) { Write-Host "==> $Text" -ForegroundColor Cyan }
function Write-Ok([string]$Text) { Write-Host "    OK: $Text" -ForegroundColor Green }
function Write-Note([string]$Text) { Write-Host "    $Text" }
function Write-Attention([string]$Text) { Write-Host "    ATTENTION: $Text" -ForegroundColor Yellow }

function Stop-WithError([string]$Text) {
    Write-Host ""
    Write-Host "ERROR: $Text" -ForegroundColor Red
    exit 1
}

function Get-SdkDir {
    foreach ($candidate in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk")) {
        if ($candidate -and (Test-Path (Join-Path $candidate 'platform-tools\adb.exe'))) { return $candidate }
    }
    Stop-WithError 'Android SDK not found. Install Android Studio or set ANDROID_HOME.'
}

function Get-JavaHome {
    foreach ($candidate in @($env:JAVA_HOME, "$env:ProgramFiles\Android\Android Studio\jbr")) {
        if ($candidate -and (Test-Path (Join-Path $candidate 'bin\java.exe'))) { return $candidate }
    }
    Stop-WithError 'No JDK found. Install Android Studio or set JAVA_HOME.'
}

function Get-BuildToolsDir {
    $root = Join-Path (Get-SdkDir) 'build-tools'
    $latest = Get-ChildItem $root -Directory |
        Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
        Sort-Object { [version]$_.Name } -Descending |
        Select-Object -First 1
    if (-not $latest) { Stop-WithError "No build tools found in $root." }
    return $latest.FullName
}

function Initialize-BuildEnvironment {
    $env:JAVA_HOME = Get-JavaHome
    $env:ANDROID_HOME = Get-SdkDir
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
    # On Windows, Java creates internal pipes as AF_UNIX sockets in the temp folder. This fails in
    # some environments ("Unable to establish loopback connection"); a dedicated folder helps.
    # Short path without spaces (JAVA_TOOL_OPTIONS splits on spaces); it fails under AppData.
    $socketDir = Join-Path $env:SystemDrive 'Temp\pairspot-ud'
    New-Item -ItemType Directory -Force $socketDir | Out-Null
    $env:JAVA_TOOL_OPTIONS = "$env:JAVA_TOOL_OPTIONS -Djdk.net.unixdomain.tmpdir=$socketDir".Trim()
}

# adb from the Android SDK, from a platform-tools folder next to the scripts (release package)
# or from PATH. Without a full SDK only the platform-tools are needed.
$script:AdbPath = $null
function Get-AdbPath {
    if ($script:AdbPath) { return $script:AdbPath }
    $candidates = @(
        (Join-Path $PairSpot.Root 'platform-tools\adb.exe'),
        $(if ($env:ANDROID_HOME) { Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe' }),
        $(if ($env:ANDROID_SDK_ROOT) { Join-Path $env:ANDROID_SDK_ROOT 'platform-tools\adb.exe' }),
        (Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe')
    )
    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path $candidate)) { $script:AdbPath = $candidate; return $candidate }
    }
    $onPath = Get-Command adb.exe -ErrorAction SilentlyContinue
    if ($onPath) { $script:AdbPath = $onPath.Source; return $script:AdbPath }
    Stop-WithError ('adb not found. Install the Android SDK Platform Tools and put the platform-tools folder ' +
        'next to install.cmd (or add it to PATH).')
}

function Invoke-Adb {
    & (Get-AdbPath) @args
}

function Assert-Device {
    $lines = @(Invoke-Adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '\S' })
    $ready = @($lines | Where-Object { $_ -match "`tdevice$" })
    $unauthorized = @($lines | Where-Object { $_ -match "`tunauthorized$" })
    if ($ready.Count -eq 0 -and $unauthorized.Count -gt 0) {
        Stop-WithError 'The phone is asking for USB debugging permission. Please confirm on the display and run again.'
    }
    if ($ready.Count -eq 0) {
        Stop-WithError 'No phone found. Check: USB data cable, Developer options > USB debugging on.'
    }
    if ($ready.Count -gt 1 -and -not $env:ANDROID_SERIAL) {
        Stop-WithError 'Multiple devices connected. Connect only one or set ANDROID_SERIAL.'
    }
}

# Path of the installed APK, or $null. Strictly validated because it ends up in a shell command.
function Get-InstalledApkPath {
    $lines = @(Invoke-Adb shell pm path $PairSpot.Package)
    foreach ($line in $lines) {
        if ($line -match '^package:(/data/app/[A-Za-z0-9._=~+/-]+/base\.apk)\s*$') { return $Matches[1] }
    }
    return $null
}

# Only processes of the shell user with exactly this name - a foreign process using the same
# name does not count.
function Get-DaemonPids {
    $pids = @()
    foreach ($line in @(Invoke-Adb shell ps -A -o 'PID,USER,NAME')) {
        $parts = ([string]$line).Trim() -split '\s+'
        if ($parts.Count -eq 3 -and $parts[1] -eq 'shell' -and $parts[2] -eq $PairSpot.NiceName -and
                $parts[0] -match '^\d+$') {
            $pids += $parts[0]
        }
    }
    return $pids
}

function Get-DaemonPid {
    $pids = @(Get-DaemonPids)
    if ($pids.Count -gt 0) { return $pids[0] }
    return $null
}

function Stop-PairSpotDaemon {
    $pids = @(Get-DaemonPids)
    if ($pids.Count -eq 0) { return }
    Write-Step "Stopping running daemon (PID $($pids -join ', '))"
    foreach ($p in $pids) { Invoke-Adb shell kill $p | Out-Null }
    Start-Sleep -Seconds 1
    if (Get-DaemonPid) { Stop-WithError 'Could not stop the old daemon.' }
    Write-Ok 'stopped'
}

function Show-DaemonLog {
    Write-Step 'Recent daemon messages (logcat)'
    Invoke-Adb logcat -d -t 15 -s $PairSpot.LogTag | ForEach-Object { Write-Note $_ }
}

# SHA-256 of the APK that install.ps1 installed. The daemon runs as shell, so it is only started
# from exactly that file: an app installed under the same package name by someone else must never
# get shell rights.
$InstalledHashFile = Join-Path $PairSpot.Root 'dist\installed.sha256'

function Assert-InstalledApkIsOurs([string]$ApkPath) {
    if (-not (Test-Path $InstalledHashFile)) {
        Stop-WithError 'No record of an APK installed by install.cmd on this PC. Run install.cmd first.'
    }
    $expected = (Get-Content $InstalledHashFile -Raw).Trim().ToLowerInvariant()
    $actual = (([string](Invoke-Adb shell sha256sum $ApkPath)).Trim() -split '\s+')[0].ToLowerInvariant()
    if ($expected -notmatch '^[0-9a-f]{64}$' -or $actual -ne $expected) {
        Stop-WithError 'The installed PairSpot is not the APK installed from this PC. Daemon not started. Run install.cmd.'
    }
}

function Start-PairSpotDaemon {
    Assert-Device
    $apk = Get-InstalledApkPath
    if (-not $apk) { Stop-WithError 'PairSpot is not installed. Run install.cmd first.' }
    Assert-InstalledApkIsOurs $apk
    Stop-PairSpotDaemon

    Write-Step 'Starting daemon'
    $command = "setsid nohup app_process -Djava.class.path=$apk /system/bin " +
        "--nice-name=$($PairSpot.NiceName) $($PairSpot.DaemonClass) </dev/null >/dev/null 2>&1 &"
    Invoke-Adb shell $command | Out-Null
    Start-Sleep -Seconds 3

    $daemonPid = Get-DaemonPid
    if (-not $daemonPid) {
        Show-DaemonLog
        Stop-WithError 'Daemon is not running. See messages above for details.'
    }
    $oom = ([string](Invoke-Adb shell cat /proc/$daemonPid/oom_score_adj)).Trim()
    Write-Ok "Daemon running (PID $daemonPid, oom_score_adj $oom)"
    Show-DaemonLog
}


