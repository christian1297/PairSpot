# Builds PairSpot and the optional Starter and signs both APKs with ONE throwaway key (SPEC 3.4,
# ADR-29): the Starter only accepts a PairSpot signed with its own key.
# The key only exists while this script runs and is deleted afterwards.
param([switch]$SkipTests)

. "$PSScriptRoot\common.ps1"
Initialize-BuildEnvironment

# Tool output on stderr arrives as error records: keep the text, drop empty lines and the JDK
# notices about JAVA_TOOL_OPTIONS and native access in Gradle and apksigner (not actionable here).
$ignoredToolOutput = 'Picked up JAVA_TOOL_OPTIONS|^WARNING: (A restricted method|java\.lang\.System::load|Use --enable-native-access|Restricted methods)'
function Format-ToolOutput {
    process {
        $line = if ($_ -is [System.Management.Automation.ErrorRecord]) { $_.Exception.Message } else { "$_" }
        if ($line.Trim() -and $line -notmatch $ignoredToolOutput) { Write-Note $line }
    }
}

# The Starter's native pairing code needs BoringSSL (git submodule, SPEC 2.8.8).
if (-not (Test-Path (Join-Path $PairSpot.Root 'starter\third_party\boringssl\CMakeLists.txt'))) {
    Stop-WithError "BoringSSL is missing. Run: git submodule update --init --depth 1"
}

$tasks = @(':app:assembleRelease', ':starter:assembleRelease')
if (-not $SkipTests) {
    $tasks = @(':daemon:testDebugUnitTest', ':app:testDebugUnitTest', ':starter:testDebugUnitTest') + $tasks
}

Write-Step "Building ($($tasks -join ', '))"
Push-Location $PairSpot.Root
try {
    & .\gradlew.bat --no-daemon -q @tasks 2>&1 | Format-ToolOutput
    if ($LASTEXITCODE -ne 0) { Stop-WithError 'Build or unit tests failed.' }
} finally {
    Pop-Location
}
Write-Ok 'Build succeeded'

# Unsigned APK and version of a module.
function Get-ModuleOutput([string]$Module) {
    $outputDir = Join-Path $PairSpot.Root "$Module\build\outputs\apk\release"
    $metadata = Get-Content (Join-Path $outputDir 'output-metadata.json') -Raw | ConvertFrom-Json
    @{
        Unsigned = Join-Path $outputDir $metadata.elements[0].outputFile
        Version  = $metadata.elements[0].versionName
    }
}
$app = Get-ModuleOutput 'app'
$starter = Get-ModuleOutput 'starter'
# One release, one version: the tag check of the release workflow relies on it.
if ($app.Version -ne $starter.Version) {
    Stop-WithError "versionName differs: app $($app.Version), starter $($starter.Version)."
}

$dist = Join-Path $PairSpot.Root 'dist'
New-Item -ItemType Directory -Force $dist | Out-Null
$app.Signed = Join-Path $dist "pairspot-$($app.Version).apk"
$starter.Signed = Join-Path $dist "pairspot-starter-$($starter.Version).apk"
# Old files of the same version carry another key: if signing stops halfway, no mismatched pair remains.
Remove-Item $app.Signed, $starter.Signed -ErrorAction SilentlyContinue

$buildTools = Get-BuildToolsDir
$work = Join-Path ([IO.Path]::GetTempPath()) ("pairspot-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $work | Out-Null
try {
    Write-Step 'Generating throwaway key and signing both APKs'
    $bytes = New-Object byte[] 32
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $env:PAIRSPOT_KS_PASS = [Convert]::ToBase64String($bytes)
    $keystore = Join-Path $work 'throwaway.p12'

    & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -noprompt -storetype PKCS12 -keystore $keystore `
        -storepass:env PAIRSPOT_KS_PASS -alias pairspot -keyalg EC -groupname secp256r1 `
        -validity 36500 -dname 'CN=PairSpot throwaway key' 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { Stop-WithError 'Could not generate key.' }

    $certs = @()
    foreach ($module in $app, $starter) {
        $aligned = Join-Path $work 'aligned.apk'
        & (Join-Path $buildTools 'zipalign.exe') -f 4 $module.Unsigned $aligned
        if ($LASTEXITCODE -ne 0) { Stop-WithError 'zipalign failed.' }

        & (Join-Path $buildTools 'apksigner.bat') sign --ks $keystore --ks-pass env:PAIRSPOT_KS_PASS `
            --ks-key-alias pairspot --v4-signing-enabled false --out $module.Signed $aligned 2>&1 | Format-ToolOutput
        if ($LASTEXITCODE -ne 0) { Stop-WithError 'Signing failed.' }
        Remove-Item $aligned

        $certLine = & (Join-Path $buildTools 'apksigner.bat') verify --print-certs $module.Signed 2>&1 |
            Where-Object { "$_" -match 'SHA-256 digest' } | Select-Object -First 1
        $certs += ("$certLine" -replace '^.*SHA-256 digest:\s*', '')
        Write-Ok "Signed: $($module.Signed)"
    }
    if ($certs[0] -ne $certs[1] -or -not $certs[0]) { Stop-WithError 'App and Starter are not signed with the same key.' }
    Write-Note "Certificate SHA-256 $($certs[0])"
} finally {
    Remove-Item Env:PAIRSPOT_KS_PASS -ErrorAction SilentlyContinue
    Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
}
if (Test-Path $work) {
    Write-Attention "Throwaway key could NOT be deleted: $work - please delete it manually."
    exit 1
}
Write-Ok 'Throwaway key deleted'
exit 0
