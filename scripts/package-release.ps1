# Packs the signed APK from build.ps1 together with the install scripts into a release ZIP
# (dist\release\). Used by the release workflow; also works locally after build.cmd.
. "$PSScriptRoot\common.ps1"

$dist = Join-Path $PairSpot.Root 'dist'
$apk = Get-ChildItem $dist -Filter 'pairspot-*.apk' -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $apk) { Stop-WithError 'No signed APK in dist\. Run build.cmd first.' }
$version = $apk.BaseName -replace '^pairspot-', ''

$out = Join-Path $dist 'release'
$stage = Join-Path $out "pairspot-$version"
Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force (Join-Path $stage 'scripts'), (Join-Path $stage 'dist') | Out-Null

function Get-Sha256([string]$Path) { (Get-FileHash $Path -Algorithm SHA256).Hash.ToLowerInvariant() }

Write-Step "Packing release $version"
foreach ($file in 'install.cmd', 'start-daemon.cmd', 'README.md', 'LICENSE', 'THIRD_PARTY_NOTICES.md') {
    Copy-Item (Join-Path $PairSpot.Root $file) $stage
}
foreach ($file in 'common.ps1', 'install.ps1', 'start-daemon.ps1') {
    Copy-Item (Join-Path $PSScriptRoot $file) (Join-Path $stage 'scripts')
}
Copy-Item $apk.FullName (Join-Path $stage 'dist')
# install.ps1 checks the APK against this before installing.
"$(Get-Sha256 $apk.FullName)  $($apk.Name)" | Set-Content (Join-Path $stage 'dist\SHA256SUMS') -Encoding ascii

$zip = Join-Path $out "pairspot-$version-windows.zip"
Compress-Archive -Path $stage -DestinationPath $zip
$apkCopy = Join-Path $out $apk.Name
Copy-Item $apk.FullName $apkCopy
Remove-Item $stage -Recurse -Force

# Checksums of the release assets themselves.
@($apkCopy, $zip) | ForEach-Object { "$(Get-Sha256 $_)  $(Split-Path $_ -Leaf)" } |
    Set-Content (Join-Path $out 'SHA256SUMS') -Encoding ascii
Write-Ok "Release files in $out"
Get-ChildItem $out | ForEach-Object { Write-Note $_.Name }
exit 0
