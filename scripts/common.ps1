# Shared functions of the PairSpot scripts (loaded via dot-sourcing).
Set-StrictMode -Version 2.0

$PairSpot = @{
    Package     = 'io.github.christian1297.pairspot'
    # Optional Starter (SPEC 2.8): separate APK, same throwaway key as the app.
    StarterPackage = 'io.github.christian1297.pairspot.starter'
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

# Messages adb wrote to stderr during the last Invoke-Adb call (for error texts).
$script:AdbErrors = @()

# Runs adb. Standard output goes to the pipeline. On stderr, a transport error ("error: device
# not found", "more than one device", "device offline", ...) stops the script with adb's own text
# instead of a confusing follow-up error; server start notices are dropped, anything else is shown.
function Invoke-Adb {
    $script:AdbErrors = @()
    $output = & (Get-AdbPath) @args 2>&1
    foreach ($item in $output) {
        if ($item -isnot [System.Management.Automation.ErrorRecord]) { $item; continue }
        $text = $item.ToString().Trim()
        if (-not $text -or $text.StartsWith('* ')) { continue }
        # Case-sensitive: only adb's own lowercase messages, not stderr of a command on the phone.
        # adb prefixes its messages with its program name ("adb.exe:" on Windows). The prefix is
        # required, so a lowercase "error:" printed by a command on the phone does not stop the script.
        if ($text -cmatch '^adb(\.exe)?: error: (.+)$') { Stop-WithError "adb: $($Matches[2])" }
        if ($text -cmatch "^adb(\.exe)?: (device '.+' not found|no devices/emulators found|more than one device.*)$") {
            Stop-WithError "adb: $($Matches[2])"
        }
        $script:AdbErrors += $text
        Write-Note $text
    }
}

# Parses "adb devices -l" into objects. Pure function, see scripts\test\Test-Devices.ps1.
function ConvertFrom-AdbDeviceList([string[]]$Lines) {
    foreach ($line in $Lines) {
        if ($line -notmatch '^(\S+)\s+(device|unauthorized|authorizing|offline|connecting|no permissions)\b(.*)$') { continue }
        $serial = $Matches[1]; $state = $Matches[2]; $rest = $Matches[3]
        $model = if ($rest -match '\bmodel:(\S+)') { $Matches[1] -replace '_', ' ' } else { '' }
        # Told apart by the serial: Windows adb omits the usb: field. Wi-Fi debugging shows up as
        # ip:port or as an mDNS name (adb-<serial>-<id>._adb-tls-connect._tcp).
        $connection = if ($serial -like 'emulator-*') { 'emulator' }
            elseif ($serial -match ':\d+$|\._adb-tls-') { 'Wi-Fi' }
            else { 'USB' }
        [pscustomobject]@{ Serial = $serial; State = $state; Model = $model; Connection = $connection }
    }
}

function Format-Device($Device) {
    $name = if ($Device.Model) { $Device.Model } else { 'Android device' }
    return "$name ($($Device.Connection), $($Device.Serial))"
}

# Picks the phone and binds every following adb call to it (ANDROID_SERIAL, this process only),
# so a second device - another phone, an emulator, or the same phone over Wi-Fi debugging - can
# never interfere. Waits for the USB debugging confirmation instead of giving up at once.
function Select-Device([int]$TimeoutSeconds = 60, [int]$GraceSeconds = 3) {
    $wanted = $env:ANDROID_SERIAL
    $clock = [System.Diagnostics.Stopwatch]::StartNew()
    $told = @{}
    while ($true) {
        $devices = @(ConvertFrom-AdbDeviceList @(Invoke-Adb devices -l))
        if ($wanted) { $devices = @($devices | Where-Object { $_.Serial -eq $wanted }) }
        # USB first: a daemon started over Wi-Fi debugging dies when Wi-Fi debugging is turned off.
        $ready = @(@($devices | Where-Object { $_.State -eq 'device' -and $_.Connection -eq 'USB' }) +
            @($devices | Where-Object { $_.State -eq 'device' -and $_.Connection -ne 'USB' }))
        $pending = @($devices | Where-Object { $_.State -ne 'device' })
        # Waiting for a confirmation on a phone's display: that phone may be the one the user
        # means, so never pick another device meanwhile.
        $unconfirmed = @($pending | Where-Object { $_.State -in 'unauthorized', 'authorizing' })
        $elapsed = $clock.Elapsed.TotalSeconds
        $settled = $pending.Count -eq 0 -or ($unconfirmed.Count -eq 0 -and $elapsed -ge $GraceSeconds)

        if ($ready.Count -eq 1 -and $settled) { $chosen = $ready[0]; break }
        if ($ready.Count -gt 1 -and $settled) { $chosen = Read-DeviceChoice $ready; break }
        # Not confirmed in time, but other devices are ready: ask instead of choosing silently.
        if ($ready.Count -ge 1 -and $unconfirmed.Count -gt 0 -and $elapsed -ge $TimeoutSeconds) {
            Write-Attention "$(@($unconfirmed | ForEach-Object { Format-Device $_ }) -join ', ') was not confirmed."
            $chosen = Read-DeviceChoice $ready; break
        }

        foreach ($d in $pending) {
            $key = "$($d.Serial)/$($d.State)"
            if ($told.ContainsKey($key)) { continue }
            $told[$key] = $true
            if ($d.State -eq 'unauthorized') {
                Write-Attention ('The phone asks "Allow USB debugging?". Confirm on its display ' +
                    '(tick "Always allow from this computer"). Waiting...')
            } elseif ($d.State -eq 'no permissions') {
                Write-Attention "No permission to access $($d.Serial). Check the USB driver or try another USB port."
            } else {
                Write-Note "Waiting for $(Format-Device $d) ($($d.State))..."
            }
        }

        if ($elapsed -ge $TimeoutSeconds) {
            if ($pending | Where-Object { $_.State -eq 'unauthorized' }) {
                Stop-WithError 'USB debugging was not confirmed on the phone. Confirm it and run again.'
            }
            if ($wanted) { Stop-WithError "Device $wanted (ANDROID_SERIAL) not found." }
            Stop-WithError 'No phone found. Check: USB data cable, Developer options > USB debugging on.'
        }
        # Without any device after a few seconds there is nothing to wait for.
        if ($devices.Count -eq 0 -and $elapsed -ge 10) { $TimeoutSeconds = 0 }
        Start-Sleep -Seconds 1
    }
    $env:ANDROID_SERIAL = $chosen.Serial
    Write-Ok "Phone: $(Format-Device $chosen)"
    if ($chosen.Connection -eq 'Wi-Fi') {
        Write-Attention ('Connected over Wi-Fi debugging. The service stops when Wi-Fi debugging is turned off; ' +
            'a USB connection is recommended.')
    }
}

# No console to ask (e.g. started from another program): then the choice must come from ANDROID_SERIAL.
function Test-InputRedirected { [Console]::IsInputRedirected }

function Read-DeviceChoice($Devices) {
    Write-Step 'Choose the device:'
    for ($i = 0; $i -lt $Devices.Count; $i++) { Write-Note "$($i + 1)) $(Format-Device $Devices[$i])" }
    if (Test-InputRedirected) {
        Stop-WithError 'No console to choose the device. Connect only the wanted phone or set ANDROID_SERIAL to its serial.'
    }
    while ($true) {
        $answer = Read-Host "    Use which device? (1-$($Devices.Count), Enter = cancel)"
        if (-not $answer) { Stop-WithError 'Cancelled.' }
        $n = 0
        if ([int]::TryParse($answer, [ref]$n) -and $n -ge 1 -and $n -le $Devices.Count) { return $Devices[$n - 1] }
        Write-Note "Please enter a number from 1 to $($Devices.Count)."
    }
}

# Newest APK of the app or of the Starter in $Dir (pairspot-<version>.apk, pairspot-starter-<version>.apk).
function Get-DistApk([string]$Dir, [switch]$Starter) {
    $pattern = if ($Starter) { '^pairspot-starter-\d' } else { '^pairspot-\d' }
    Get-ChildItem $Dir -Filter 'pairspot-*.apk' -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match $pattern } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
}

# Release package: an APK must match the published checksum (damaged or swapped download).
# Without SHA256SUMS (source checkout) there is nothing to compare.
function Assert-ApkChecksum($Apk) {
    $sums = Join-Path (Split-Path $Apk.FullName) 'SHA256SUMS'
    if (-not (Test-Path $sums)) { return }
    $expected = $null
    foreach ($line in Get-Content $sums) {
        if ($line -match "^([0-9a-fA-F]{64})\s+\*?$([regex]::Escape($Apk.Name))\s*$") { $expected = $Matches[1].ToLowerInvariant() }
    }
    $actual = (Get-FileHash $Apk.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    if (-not $expected -or $actual -ne $expected) { Stop-WithError "$($Apk.Name) does not match SHA256SUMS. Download the release again." }
    Write-Ok "Checksum of $($Apk.Name) verified"
}

# Yes/no question; $Default when Enter is pressed. Without a console nothing is asked: $null.
function Read-YesNo([string]$Question, [bool]$Default) {
    if (Test-InputRedirected) { return $null }
    $hint = if ($Default) { '(Y/n)' } else { '(y/N)' }
    while ($true) {
        $answer = "$(Read-Host "    $Question $hint")".Trim().ToLowerInvariant()
        if (-not $answer) { return $Default }
        if ($answer -in 'y', 'yes', 'j', 'ja') { return $true }
        if ($answer -in 'n', 'no', 'nein') { return $false }
        Write-Note 'Please answer y or n.'
    }
}

# Kept for the existing call sites: select once per script run.
function Assert-Device {
    if (-not $script:DeviceSelected) {
        Select-Device
        $script:DeviceSelected = $true
    }
}
$script:DeviceSelected = $false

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

# Messages since $Since (phone time in epoch seconds), with a PID only those of that process.
function Show-DaemonLog([string]$Since, [string]$DaemonPid = '') {
    Write-Step 'Recent daemon messages (logcat)'
    $range = if ($Since -match '^\d+$') { @('-T', "$Since.000") } else { @() }
    # Filter first, then take the last lines ("-t" would count lines of the whole log).
    @(Invoke-Adb logcat -d @range -s $PairSpot.LogTag) |
        Where-Object { $_ -notmatch '^-+ beginning of' -and (-not $DaemonPid -or $_ -match "^\S+ \S+\s+$DaemonPid\s") } |
        Select-Object -Last 8 | ForEach-Object { Write-Note $_ }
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
    $since = ([string](Invoke-Adb shell date +%s)).Trim()
    $command = "setsid nohup app_process -Djava.class.path=$apk /system/bin " +
        "--nice-name=$($PairSpot.NiceName) $($PairSpot.DaemonClass) </dev/null >/dev/null 2>&1 &"
    Invoke-Adb shell $command | Out-Null
    Start-Sleep -Seconds 3

    $daemonPid = Get-DaemonPid
    if (-not $daemonPid) {
        Show-DaemonLog $since
        Stop-WithError 'Daemon is not running. See messages above for details.'
    }
    $oom = ([string](Invoke-Adb shell cat /proc/$daemonPid/oom_score_adj)).Trim()
    Write-Ok "Daemon running (PID $daemonPid, oom_score_adj $oom)"
    Show-DaemonLog $since $daemonPid
}


