# Builds PairSpot and signs the APK with a throwaway key (SPEC 3.4).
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

$tasks = @(':app:assembleRelease')
if (-not $SkipTests) { $tasks = @(':daemon:testDebugUnitTest', ':app:testDebugUnitTest') + $tasks }

Write-Step "Building ($($tasks -join ', '))"
Push-Location $PairSpot.Root
try {
    & .\gradlew.bat --no-daemon -q @tasks 2>&1 | Format-ToolOutput
    if ($LASTEXITCODE -ne 0) { Stop-WithError 'Build or unit tests failed.' }
} finally {
    Pop-Location
}
Write-Ok 'Build succeeded'

$outputDir = Join-Path $PairSpot.Root 'app\build\outputs\apk\release'
$unsigned = Join-Path $outputDir 'app-release-unsigned.apk'
$metadata = Get-Content (Join-Path $outputDir 'output-metadata.json') -Raw | ConvertFrom-Json
$version = $metadata.elements[0].versionName

$dist = Join-Path $PairSpot.Root 'dist'
New-Item -ItemType Directory -Force $dist | Out-Null
$signed = Join-Path $dist "pairspot-$version.apk"

$buildTools = Get-BuildToolsDir
$work = Join-Path ([IO.Path]::GetTempPath()) ("pairspot-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $work | Out-Null
try {
    Write-Step 'Generating throwaway key and signing'
    $bytes = New-Object byte[] 32
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $env:PAIRSPOT_KS_PASS = [Convert]::ToBase64String($bytes)
    $keystore = Join-Path $work 'throwaway.p12'
    $aligned = Join-Path $work 'aligned.apk'

    & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -noprompt -storetype PKCS12 -keystore $keystore `
        -storepass:env PAIRSPOT_KS_PASS -alias pairspot -keyalg EC -groupname secp256r1 `
        -validity 36500 -dname 'CN=PairSpot throwaway key' 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { Stop-WithError 'Could not generate key.' }

    & (Join-Path $buildTools 'zipalign.exe') -f 4 $unsigned $aligned
    if ($LASTEXITCODE -ne 0) { Stop-WithError 'zipalign failed.' }

    & (Join-Path $buildTools 'apksigner.bat') sign --ks $keystore --ks-pass env:PAIRSPOT_KS_PASS `
        --ks-key-alias pairspot --v4-signing-enabled false --out $signed $aligned 2>&1 | Format-ToolOutput
    if ($LASTEXITCODE -ne 0) { Stop-WithError 'Signing failed.' }

    $certLine = & (Join-Path $buildTools 'apksigner.bat') verify --print-certs $signed 2>&1 |
        Where-Object { "$_" -match 'SHA-256 digest' } | Select-Object -First 1
    Write-Ok "Signed: $signed"
    if ($certLine) { Write-Note ("Certificate " + ("$certLine" -replace '^.*SHA-256 digest:\s*', 'SHA-256 ')) }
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

