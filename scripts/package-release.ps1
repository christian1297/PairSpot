# Packs the signed APKs from build.ps1 together with the install scripts into a release ZIP
# (dist\release\). The release also carries both APKs individually: the Starter can be installed
# on the phone without a PC (SPEC S2). Used by the release workflow; also works locally after build.cmd.
. "$PSScriptRoot\common.ps1"

$dist = Join-Path $PairSpot.Root 'dist'
$apk = Get-DistApk $dist
if (-not $apk) { Stop-WithError 'No signed APK in dist\. Run build.cmd first.' }
$version = $apk.BaseName -replace '^pairspot-', ''
$starterApk = Get-DistApk $dist -Starter
if (-not $starterApk -or $starterApk.BaseName -ne "pairspot-starter-$version") {
    Stop-WithError "No Starter APK of version $version in dist\. Run build.cmd first."
}

$out = Join-Path $dist 'release'
$stage = Join-Path $out "pairspot-$version"
Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force (Join-Path $stage 'scripts'), (Join-Path $stage 'dist') | Out-Null

function Get-Sha256([string]$Path) { (Get-FileHash $Path -Algorithm SHA256).Hash.ToLowerInvariant() }
# Checksum file in the usual sha256sum format with LF line ends, so `sha256sum -c` works everywhere.
function Write-Sha256Sums([string]$Path, [string[]]$Files) {
    $lines = $Files | ForEach-Object { "$(Get-Sha256 $_)  $(Split-Path $_ -Leaf)`n" }
    [IO.File]::WriteAllText($Path, -join $lines, [Text.Encoding]::ASCII)
}

Write-Step "Packing release $version"
foreach ($file in 'install.cmd', 'start-daemon.cmd', 'README.md', 'LICENSE', 'THIRD_PARTY_NOTICES.md') {
    Copy-Item (Join-Path $PairSpot.Root $file) $stage
}
foreach ($file in 'common.ps1', 'install.ps1', 'start-daemon.ps1') {
    Copy-Item (Join-Path $PSScriptRoot $file) (Join-Path $stage 'scripts')
}
# install.ps1 checks the APKs against this before installing.
$apks = @($apk, $starterApk)
$apks | ForEach-Object { Copy-Item $_.FullName (Join-Path $stage 'dist') }
Write-Sha256Sums (Join-Path $stage 'dist\SHA256SUMS') $apks.FullName

$zip = Join-Path $out "pairspot-$version-windows.zip"
Compress-Archive -Path $stage -DestinationPath $zip
$assets = @($zip)
foreach ($a in $apks) {
    $copy = Join-Path $out $a.Name
    Copy-Item $a.FullName $copy
    $assets += $copy
}
Remove-Item $stage -Recurse -Force

# Checksums of the release assets themselves.
Write-Sha256Sums (Join-Path $out 'SHA256SUMS') $assets
Write-Ok "Release files in $out"
Get-ChildItem $out | ForEach-Object { Write-Note $_.Name }
exit 0
