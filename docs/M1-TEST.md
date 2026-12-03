# M1 – Device test (MVP)

Version 0.7.3 is installed and the service is running. USB debugging must stay on (ADR-18).

To restart the service from the PC: `start-daemon.cmd`. To rebuild and reinstall: `install.cmd`.

> Note: every reinstall deletes the app settings (throwaway key). Simply go through the setup
> again afterwards.

## 0. Setup

1. Open PairSpot → **Next**.
2. **Allow access** (nearby devices) → paired devices appear → tick the trigger device(s) → **Next**.
3. Allow notifications → **Next**.
4. "Service running" must appear → **Done**.

A trigger device that is already connected is picked up when the app is opened.

At the top of the main screen, a coloured status card shows the essentials (service, hotspot, automation).
Below it: main switch, trigger devices (with "connected") and
the **last event**. The arrow at the top right refreshes the display. After each test, take a quick look at the app and note down the event.

## 1. New in 0.7.x, please check first

After installing, the setup has to be completed again (a reinstall clears the app data).

- Battery threshold while running: set a threshold above the current level, connect the trigger device with the cable plugged in → hotspot on. Unplug the cable: within about 10 minutes (longer with screen off) the hotspot goes off, message "Hotspot switched off, battery below X %". It stays off, also after plugging the cable in again, until the trigger device reconnects.
- Notifications card: four chips (switched on, switched off, held back, not switchable). Battery slider: the current value is highlighted below it and the slider no longer jumps while dragging. Turn one off and check that this message no longer appears. The switch-off message appears for one minute.
- Edit trigger devices, untick all, Save: the main switch is greyed out, the status card shows "No trigger device". Toggling the main switch no longer moves the status card.
- Trigger device connected, hotspot on, switch the hotspot off in Quick Settings, then move the battery slider: the hotspot stays off.
- Reboot the phone while the trigger device is connected: after the restart only the notice "start the service" appears, no error message.
- Below "Switch manually": "How PairSpot works" opens the help page, "Open source licenses" the license page. Back arrow and the system back gesture return to the main screen.

## 2. New in 0.6.0

- Edit trigger devices: full-screen list, the magnifier at the top filters by name.
- Refresh at the top right: spins briefly, then "Status updated" at the bottom.
- Settings → Battery threshold (last item): the slider follows your finger and snaps to Off, 10, 20, 30 or 40 % when released. The effect can only be checked when the battery is below the threshold: unplug the cable, connect the trigger device → hotspot stays off, notice "Battery level below X %". With the cable connected it turns on.
- Setup with Bluetooth turned off: step 2 shows "Bluetooth is turned off" and a button to turn it on. After turning it on, the device list appears by itself.
- Automatic refresh: leave the app open, connect a trigger device or toggle the hotspot via Quick Settings. The display follows without tapping Refresh (hotspot state after 5 s at the latest).
- Trigger device already connected, then complete the setup: it is immediately recognised as "Connected" and the hotspot turns on.
- New UI: status card at the top, setup with step indicator. Does everything fit on the screen, is everything readable (also in dark mode)?
- Red card "App can be paused" → **Open** → turn off "Pause app activity if unused" → back: the card disappears.
- Repeat G1 and G2 once: the service now only records the hotspot as "owned" once it is actually running.

## 3. Checklist

Please report the result for each row briefly (✅ / ❌ + what happened).

| No. | Procedure | Expected | Checks |
|---|---|---|---|
| G1 | Phone **not** on Wi-Fi, screen off. Connect trigger device. Repeat several times (target 20×, also with the vendor's battery saver on if possible) | Hotspot on within ≤ 15 s, short message "Hotspot on – ‹device›" (disappears after 1 minute) | F3, PoC-5 |
| G2 | Disconnect trigger device, do not reconnect | Hotspot off after ≈ 40–70 s (possibly later with screen off, Doze) | F4 |
| G3 | Disconnect and reconnect within 30 s | Hotspot stays on continuously | F4 |
| G4 | Two trigger devices connected, disconnect one (if you have two) | Hotspot stays on | F2 |
| G5 | Connect/disconnect the trigger device 5× in quick succession | No crash, final state matches the last state | Rate limit |
| G6 | Turn the hotspot on **yourself** (Quick Settings), then connect and disconnect the trigger device, wait 90 s | Hotspot stays on; event "Hotspot stays on – not started by PairSpot" | F4 |
| G7 | Connect another, non-selected BT device | Nothing happens, event unchanged | F2 |
| G8 | Setting "Switch on even on Wi-Fi" **off**. Phone on Wi-Fi, connect trigger device | Hotspot stays off; event "connected to Wi-Fi" | F6 |
| G9 | Then leave Wi-Fi or turn Wi-Fi off (trigger device stays connected), also with screen off; also walk slowly out of Wi-Fi range | Hotspot on ≤ 15 s after Wi-Fi loss; if the watch fired during the handover, at the latest about 30 s (re-check, ADR-21) | F6, PoC-11 |
| G21 | Setting "Switch on even on Wi-Fi" **on**. Phone on Wi-Fi, connect trigger device; disconnect later | Hotspot on, Wi-Fi is disconnected. After turning off: does Wi-Fi reconnect by itself? | F6 |
| G10 | dropped – hotspot and Wi-Fi at the same time does not work on the test device (PoC-12) | – | – |
| G11 | Airplane mode on, Bluetooth back on, connect trigger device | No action, no message; event "Airplane mode" | F7 |
| G12 | Mobile data off, connect trigger device | Notice "Hotspot stays off", hotspot off | F7, PoC-13 |
| G13 | Stop the service on the PC: `adb shell pkill -f pairspotd` (with several devices: `adb -s <serial> shell …`), then connect trigger device | After approx. 25 s problem message "Service not running"; then `start-daemon.cmd` | F5, PoC-10 |
| G14 | Reboot the phone | After startup, notice "PairSpot service not running"; then `start-daemon.cmd` | F9 |
| G15 | Run `install.cmd` again (update) | Set up the app again, then G1 works | PoC-15 |
| G16 | dropped in M1 – defence against foreign apps is covered by unit tests and the binder origin check | – | – |
| G17 | Unplug cable, leave the phone overnight (vendor's battery saver on), G1 in the morning | Hotspot turns on | PoC-4 |
| G18 | dropped – USB debugging stays on (ADR-18) | – | – |
| G19 | Battery consumption over 24 h (Settings → Battery → PairSpot) | No measurable consumption by PairSpot | Idle operation |
| G20 | No cellular network (e.g. basement), connect trigger device | Message with an understandable reason, or hotspot on without Internet – please describe | Failure mode |

Additionally:

- **Bluetooth off** while the trigger device is connected → hotspot off immediately, event "Hotspot turned off (Bluetooth off)"? (PoC-14)
- **Automation switch off**, connect trigger device → nothing happens. Switch back on while
  the device is connected → hotspot turns on.
- **Change trigger devices**: deselect a connected device → hotspot off after ≈ 40–70 s.
- With a car as the trigger device: does it connect to the hotspot automatically? (PoC-7)

## 4. In case of problems

On the PC in the project folder – shows the latest messages from app and service (without device addresses):

```
adb logcat -d -s PairSpot:* PairSpotD:*
```

Simply paste the output here.
