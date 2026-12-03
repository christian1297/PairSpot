# Offline test of the device selection in common.ps1 (no phone needed, not part of the release).
# Run: powershell -NoProfile -ExecutionPolicy Bypass -File scripts\test\Test-Devices.ps1
. "$PSScriptRoot\..\common.ps1"

$script:failures = 0
function Assert-Equal($Expected, $Actual, [string]$Name) {
    if ("$Expected" -ceq "$Actual") { Write-Host "  ok    $Name" -ForegroundColor Green }
    else { Write-Host "  FAIL  $Name - expected '$Expected', got '$Actual'" -ForegroundColor Red; $script:failures++ }
}

# Replace adb, errors and prompts with fakes. The fake device list can change per call to simulate
# a phone that is confirmed while the script waits.
$script:Scenario = @()
$script:Call = 0
function Invoke-Adb {
    $index = [Math]::Min($script:Call, $script:Scenario.Count - 1)
    $script:Call++
    'List of devices attached'
    $script:Scenario[$index]
}
function Stop-WithError([string]$Text) { throw "STOP: $Text" }
function Start-Sleep { }
function Write-Ok([string]$Text) { }
function Write-Note([string]$Text) { }
function Write-Step([string]$Text) { }
function Write-Attention([string]$Text) { }
$script:Answer = ''
function Read-Host { $script:Answer }
function Test-InputRedirected { $false }

function Invoke-Selection([object[]]$Lists, [string]$Serial = '', [int]$Timeout = 5, [int]$Grace = 2) {
    $script:Scenario = $Lists; $script:Call = 0
    $env:ANDROID_SERIAL = $Serial
    try { Select-Device -TimeoutSeconds $Timeout -GraceSeconds $Grace; return $env:ANDROID_SERIAL }
    catch { return [string]$_.Exception.Message }
    finally { $env:ANDROID_SERIAL = '' }
}

$usb = 'SERIAL0001             device usb:1-1 product:demo model:Demo_Phone device:demo transport_id:2'
$wifi = 'adb-SERIAL0001-AbCd._adb-tls-connect._tcp device product:demo model:Demo_Phone device:demo transport_id:3'
$other = 'SERIAL0002            device usb:1-2 product:x model:Other_Phone device:x transport_id:4'
$unauth = 'SERIAL0001             unauthorized usb:1-1 transport_id:5'
$offline = 'emulator-5554          offline transport_id:6'
# Windows adb prints no usb: field; Wi-Fi debugging by address.
$usbWindows = 'SERIAL0003             device product:demo model:Demo_Phone device:demo transport_id:7'
$wifiIp = '192.0.2.20:41234    device product:demo model:Demo_Phone device:demo transport_id:8'

Write-Host 'Parsing'
$parsed = @(ConvertFrom-AdbDeviceList @('List of devices attached', $usb, $wifi, $unauth, $offline, '', '* daemon started successfully'))
Assert-Equal 4 $parsed.Count 'four device lines recognised'
Assert-Equal 'USB' $parsed[0].Connection 'USB connection'
Assert-Equal 'Demo Phone' $parsed[0].Model 'model with spaces'
Assert-Equal 'Wi-Fi' $parsed[1].Connection 'Wi-Fi debugging connection'
Assert-Equal 'unauthorized' $parsed[2].State 'unauthorized state'
Assert-Equal 'emulator' $parsed[3].Connection 'emulator'
$win = @(ConvertFrom-AdbDeviceList @($usbWindows, $wifiIp))
Assert-Equal 'USB' $win[0].Connection 'USB on Windows (no usb: field)'
Assert-Equal 'Wi-Fi' $win[1].Connection 'Wi-Fi debugging by ip:port'

Write-Host 'Selection'
Assert-Equal 'SERIAL0001' (Invoke-Selection @(, @($usb))) 'single phone is chosen'
Assert-Equal 'SERIAL0001' (Invoke-Selection @(@($unauth), @($unauth), @($usb))) 'waits for USB debugging confirmation'
Assert-Equal 'STOP: USB debugging was not confirmed on the phone. Confirm it and run again.' `
    (Invoke-Selection @(, @($unauth)) -Timeout 2) 'unconfirmed debugging times out cleanly'
Assert-Equal 'STOP: No phone found. Check: USB data cable, Developer options > USB debugging on.' `
    (Invoke-Selection @(, @()) -Timeout 2) 'no device'
Assert-Equal 'SERIAL0002' (Invoke-Selection @(, @($other, $offline))) 'offline second device stays out after grace'
# A phone waiting for confirmation must not lose against another ready device.
# (Once confirmed, two phones are ready, so the script asks: choice 2 is the confirmed one.)
$script:Answer = '2'
Assert-Equal 'SERIAL0001' (Invoke-Selection @(@($other, $unauth), @($other, $unauth), @($other, $usb)) -Grace 0) 'waits for confirmation although another phone is ready'
$script:Answer = '1'
Assert-Equal 'SERIAL0002' (Invoke-Selection @(, @($other, $unauth)) -Timeout 2) 'unconfirmed phone: asks instead of choosing silently'
$script:Answer = ''
Assert-Equal 'STOP: Cancelled.' (Invoke-Selection @(, @($other, $unauth)) -Timeout 2) 'unconfirmed phone: Enter cancels'
$script:Answer = '2'
Assert-Equal 'adb-SERIAL0001-AbCd._adb-tls-connect._tcp' (Invoke-Selection @(, @($usb, $wifi))) 'same phone over USB and Wi-Fi: choice 2'
$script:Answer = '1'
Assert-Equal 'SERIAL0001' (Invoke-Selection @(, @($usb, $other))) 'two phones: choice 1'
$script:Answer = ''
Assert-Equal 'STOP: Cancelled.' (Invoke-Selection @(, @($usb, $other))) 'two phones: Enter cancels'
Assert-Equal 'SERIAL0002' (Invoke-Selection @(, @($usb, $other)) -Serial 'SERIAL0002') 'ANDROID_SERIAL picks without asking'
Assert-Equal 'STOP: Device NOPE (ANDROID_SERIAL) not found.' `
    (Invoke-Selection @(, @($usb)) -Serial 'NOPE' -Timeout 2) 'ANDROID_SERIAL not connected'

if ($script:failures) { Write-Host "$script:failures test(s) failed" -ForegroundColor Red; exit 1 }
Write-Host 'All tests passed' -ForegroundColor Green
exit 0
