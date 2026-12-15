# Changelog

## 0.9.1

### PairSpot

- Fix: the hotspot could switch off up to an hour late after a longer drive. Android moves rarely
  opened apps into a standby bucket with very few alarms per hour, which held back the switch-off
  timer. New setup step "Battery usage" (can be skipped) and a warning on the main screen while
  battery usage is not "Unrestricted". No new permission.
- Warnings on the main screen are separated by dividers.

## 0.9.0

### Starter

- New main screen in the style of PairSpot: one status card ("Service running", "Service not running",
  "Not paired", "Pair again"), short hints only when something differs, one main action.
- Shows "No Wi‑Fi connected" before a start fails because of it (new permission `ACCESS_NETWORK_STATE`,
  read only while the Starter is open).
- Notices at once when a new screen lock or fingerprint made the pairing invalid.
- "How to pair" can be folded and stays available when pairing again. Setup steps until the first start.
- "Last start" with a relative date. "Delete pairing" moved to the help page.
- Starting can be cancelled while the Starter is still looking for *Wireless debugging*.
- An open pairing survives closing the Starter or a reboot; the code notification comes back.
- Says whenever *Wireless debugging* is on while nothing needs it. After pairing, the next start switches it off again.
- Hints sit together in one calm card; "How to pair" is always available at the bottom.
- New icon: PairSpot's blue and symbol, with a play triangle in place of the antenna dot.
- "Open developer options" scrolls straight to *USB debugging*.
- Hints disappear as soon as they are no longer true, e.g. after allowing notifications.
- Smooth transitions between states and pages.
- Stricter check of PairSpot's APK path; unused code removed.

## 0.8.0

### New: PairSpot Starter (optional)

Start the PairSpot service on the phone itself after a reboot, **without a PC**. Starting from the PC
stays the recommended way; the Starter is an optional second app in the release.

- Pair it once with Android's *Wireless debugging* (pairing code via a notification).
- Every start asks for your fingerprint or PIN. The key stays in the phone's Keystore and cannot be exported.
- If *Wireless debugging* was off, the Starter asks you to switch it on and switches it off again
  after the start.
- Shows whether the service is running and offers "Restart service".
- No background work: no service, no boot receiver, no alarms. English and German.
- With the Starter, PairSpot can also be installed and started without any PC: install both APKs
  on the phone (README, "Installing without a PC").

### PairSpot

- Help page: new section "Starting without a PC".
- Answers the Starter (and only the Starter, same signing key) whether its service is running.

### Install and release

- `install.cmd` asks whether to install the Starter too (`-Starter` / `-NoStarter` answer ahead).
- Both APKs are signed with the same throwaway key, so the Starter only works with the PairSpot of
  the same release. The release contains the Windows ZIP and both APKs individually, with checksums
  and build provenance attestation.

### Updating from 0.7.x

As always, a new release has a new key: `install.cmd` removes the old version, so PairSpot's settings
have to be set up again. If you use the Starter, pair it again after every update and remove the old
`pairspot-starter@phone` entry under *Wireless debugging*.
