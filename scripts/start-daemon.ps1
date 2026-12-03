# Starts the PairSpot service (replaces a running instance).

. "$PSScriptRoot\common.ps1"

Start-PairSpotDaemon

Write-Host ""
Write-Note 'You can unplug the USB cable now.'
Write-Note 'Please leave USB debugging ON - turning it off stops the service.'
