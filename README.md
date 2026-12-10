<div align="center">

# PairSpot

**Your phone's hotspot turns itself on when your car or headphones connect, and off again when they leave.**

[![CI](../../actions/workflows/ci.yml/badge.svg)](../../actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/badge/download-latest%20release-2ea44f)](../../releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
![Android 16 | 17](https://img.shields.io/badge/Android-16%20%7C%2017-3ddc84)
[![Built with AI](https://img.shields.io/badge/built%20with-AI%20assistance-8a63d2)](#how-this-project-was-made)

</div>

PairSpot is a small Android app for one job. When the phone connects over Bluetooth to a **trigger
device** you choose, such as a car stereo or a pair of headphones, it switches on
the mobile Wi-Fi hotspot. When the last trigger device disconnects, it switches the hotspot off again.

It needs **no root, no Shizuku, no Device Owner and no accessibility service**. A tiny helper service
is started once from a Windows PC over USB (ADB), and again after each phone reboot. The optional
[PairSpot Starter](#starting-without-a-pc-optional-starter) can start it on the phone itself instead.

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/main.png" width="240" alt="Main screen"><br><sub>Status at a glance</sub></td>
    <td align="center"><img src="docs/screenshots/settings.png" width="240" alt="Settings"><br><sub>Settings and notifications</sub></td>
    <td align="center"><img src="docs/screenshots/triggers.png" width="240" alt="Choosing trigger devices"><br><sub>Choosing trigger devices</sub></td>
    <td align="center"><img src="docs/screenshots/howto.png" width="240" alt="How PairSpot works"><br><sub>Built-in explanation</sub></td>
  </tr>
</table>

## Features

- **Automatic on and off.** On when a trigger device connects; off about 40–70 s after the last one
  disconnects, so a short dropout does not interrupt the hotspot.
- **Never touches your own hotspot.** PairSpot only switches off a hotspot that PairSpot switched on.
  If you turned it on yourself, it stays on.
- **Sensible conditions.** It does not switch on in airplane mode, with mobile data off, below an
  optional battery threshold, or while the phone is on Wi-Fi (unless you allow it).
- **Battery friendly.** No background service, no wake locks, no polling while the hotspot is off.
  The battery level is checked once on connect and then only every 10 minutes while PairSpot's own
  hotspot is running. While Wi-Fi holds the hotspot back, Android reports when Wi-Fi goes away
  (if that report comes during a Wi-Fi handover, PairSpot checks again at most three times, then waits).
- **Bluetooth off means hotspot off.** If you switch Bluetooth off, PairSpot's hotspot goes off immediately.
- **Quiet notifications.** Switched on, switched off, held back, not switchable: each can be turned off.
  The lock screen only shows "PairSpot", never device names.
- **Minimal permissions.** Bluetooth, notifications, network state and boot. No Internet, no location.
- English and German.

## How it works

```mermaid
flowchart LR
    BT[Trigger device<br>connects or disconnects] --> APP
    subgraph Phone
        APP["PairSpot app<br><i>normal app, no special rights</i><br>checks Wi-Fi, mobile data, battery"]
        D["PairSpot service<br><i>shell user, started via ADB</i><br>only ON, OFF, STATUS"]
        T[Android tethering]
        APP -- "2-byte binder call" --> D
        D --> T
    end
    PC[Windows PC<br>start-daemon.cmd] -. "once per reboot, over USB" .-> D
```

The **app** reacts to Bluetooth, network and boot events and decides whether the hotspot should be on.
It has no special rights.

Switching the hotspot needs a permission that normal apps do not get. That is the job of the
**service** (the *daemon*), which runs as Android's shell user. It is loaded from the installed APK,
started by a PC script, and understands exactly three commands. It accepts them only from the PairSpot
app with the signing certificate it was started with.

Details are in [SPEC.md](SPEC.md): architecture, protocol, threat model and design decisions.

## Requirements

- A phone with **Android 16 or 17**. Developed and tested on one device with Android 16.
- **Developer options → USB debugging switched on, and left on.** Turning it off stops the service
  (see [Security](#security)).
- The hotspot set up once in Android's settings (name and password). PairSpot only switches it.
- A **Windows PC** and a USB data cable, for installing and after each phone reboot. Not needed if
  you use the [Starter](#starting-without-a-pc-optional-starter).

## Installation

1. Download `pairspot-<version>-windows.zip` from the [latest release](../../releases/latest) and unpack it.
2. Download Google's [SDK Platform Tools for Windows](https://developer.android.com/tools/releases/platform-tools)
   and put the `platform-tools` folder next to `install.cmd`. If `adb` is already on your PATH or an
   Android SDK is installed, you can skip this.
3. On the phone, enable **Developer options → USB debugging** and connect it to the PC. Allow the PC
   when the phone asks (tick "Always allow from this computer"). If several phones are connected, the
   scripts ask which one to use.
4. Double-click **`install.cmd`**. It checks the APK against `SHA256SUMS`, installs it, and starts the service.
5. Open PairSpot on the phone and follow the setup.

**After every phone reboot**, connect the phone and run **`start-daemon.cmd`**. PairSpot shows a
reminder. Then you can unplug the cable.

> **Updates.** Every release is signed with a fresh throwaway key, and no key is ever stored.
> Installing a new version therefore first removes the old one, so settings have to be set up again.
> `install.cmd` does this for you.

## Starting without a PC (optional Starter)

**PairSpot Starter** is a second, optional app in every release (`pairspot-starter-<version>.apk`).
It starts the service on the phone itself, over Android's *Wireless debugging*, so a reboot no longer
needs the PC. Starting from the PC stays the recommended way; the Starter is a convenience.

- **Install:** `install.cmd` asks whether to install the Starter too (`install.cmd -Starter` or
  `-NoStarter` answers ahead). The Starter only accepts the PairSpot of the same release, because
  both are signed with the same throwaway key.
- **Pair once:** open the Starter, tap *Pair* and follow the three steps. Android shows a pairing
  code; you type it into the Starter's notification. Android then lists the Starter as
  `pairspot-starter@phone` under *Paired devices*.
- **Start:** tap *Start service* and confirm with your fingerprint or PIN. If *Wireless debugging*
  is off, the Starter opens the setting for you to switch it on, and switches it off again afterwards.
  If it was already on, it stays on. The phone has to be on Wi-Fi for that (Android's rule).
- **Status:** the Starter shows whether the service is running; PairSpot answers that question only
  for the Starter.
- **Expiry:** Android forgets a wireless debugging pairing that has not been used for 7 days. The
  Starter then asks you to pair again.
- **Updates:** a new release has a new key, so `install.cmd` reinstalls the Starter as well. Pair it
  again afterwards and remove the old `pairspot-starter@phone` entry in *Wireless debugging*.

USB debugging still has to stay on: the Starter refuses to start without it. The Starter has no
service, no boot receiver and no background work; it only runs while you have it open.

### Installing without a PC

With the Starter, a PC is not needed at all:

1. On the phone, download `pairspot-<version>.apk` and `pairspot-starter-<version>.apk` from the
   **same** [release](../../releases/latest) and install both, PairSpot first. Android asks to allow
   installing from the browser or file manager, and Play Protect asks to confirm each app.
2. Enable **Developer options → USB debugging** (no cable needed).
3. Open the Starter, pair it once and tap *Start service*. Then open PairSpot and follow the setup.

What `install.cmd` does for you is then up to you:

- **Checking the download.** Nothing compares the APKs with `SHA256SUMS` on the phone. Check them
  yourself if you want to (see [Verifying a release](#verifying-a-release-optional)). After that,
  the Starter only works with a PairSpot carrying its own key.
- **Updates.** Android refuses to install a new release over the old one (different key). Uninstall
  both apps first, then install the new ones; settings are lost and the Starter has to be paired again.

### Verifying a release (optional)

Releases are built by GitHub Actions directly from the tagged commit. Each comes with a signed build
provenance attestation. With the [GitHub CLI](https://cli.github.com/) you can check that a download
was built from this repository:

```powershell
gh attestation verify pairspot-<version>-windows.zip --repo christian1297/PairSpot
```

## Building from source

Requirements: Android Studio (for its JDK) and the Android SDK with platform 37.2, Build-Tools 37.0.0,
platform-tools, NDK 30.0.16248370 and CMake 4.1.2 (the last two for the Starter's pairing code).
BoringSSL is a git submodule at a pinned commit:

```powershell
git submodule update --init --depth 1
.\build.cmd      # unit tests, release build, signing with a throwaway key -> dist\
.\install.cmd    # build, install on the connected phone, start the service
```

[`scripts/build.ps1`](scripts/build.ps1) creates a signing key with a random password, signs both
APKs with it and deletes the key again. The scripts find the JDK and SDK in Android Studio's default locations,
or use `JAVA_HOME` and `ANDROID_HOME` if they are set.

## Security

PairSpot gives a helper shell rights, so it is built defensively:

- **The service can do almost nothing.** It handles hotspot on, off and status only: no strings, no
  paths, no shell commands, no code loading.
- **Only PairSpot can use it.** Every call is checked against the caller's kernel-supplied UID and
  the app's signing certificate, pinned at start. The app accepts the service's binder only from the
  shell user.
- **Only your APK gets shell rights.** The start script only starts the service from the APK that
  `install.cmd` installed from your PC, checked by SHA-256. An app someone else installed under the
  same name is refused.
- **It cleans up after itself.** Once PairSpot is uninstalled or replaced, the service refuses every
  call and exits as soon as it notices; at the latest it is gone after a reboot.

**The main residual risk is USB debugging itself.** It has to stay on, and anyone with your unlocked
phone or an authorised PC gets a full ADB shell. That is independent of PairSpot, but PairSpot makes
you keep it on. Authorise only your own PCs, keep *Wireless debugging* off when you do not need it (the Starter switches it off after a start it switched on), and revoke old USB
debugging authorisations now and then.

**The Starter** (optional) holds an ADB key, so it is locked down as well:

- **The key never leaves the phone.** It is created in the Android Keystore, cannot be exported, and
  can only be used for a few seconds after your fingerprint or PIN. A fresh key is made for every pairing.
- **It only starts PairSpot.** It sends a fixed command that starts the service from the installed
  PairSpot, after checking that PairSpot carries the same signing key and that the APK did not change
  between the check and the start (SHA-256).
- **It talks to this phone only.** The connection goes to `127.0.0.1`, to the debugging service
  announced under the name recorded at pairing. Like the adb tool on a PC, the Starter does not check
  the service's certificate; another app on the phone could pose as it. That app could not use the key
  (TLS 1.3 binds it to the connection), but it could make a start fail, keep *Wireless debugging* on,
  or make the Starter ask you to pair again.
  A success is therefore only shown once PairSpot itself confirms the service.
- **Nothing runs in the background.** No service, no boot receiver, no alarms. Notifications only
  while pairing.

The Starter cannot give itself ADB rights: you switch on *Wireless debugging* and approve the pairing
code yourself. Delete the pairing in the Starter and in *Wireless debugging* if you stop using it.

**Privacy.** No Internet permission, no telemetry, no location. Only the last event is kept, and
logs contain no device addresses.

Found a vulnerability? See [SECURITY.md](SECURITY.md).

## Permissions

| Permission | Why |
|---|---|
| `BLUETOOTH_CONNECT` | Notice trigger devices connecting and list paired devices |
| `POST_NOTIFICATIONS` | Switch, hint and error notifications (each can be turned off) |
| `ACCESS_NETWORK_STATE` | Know whether the phone is on Wi-Fi and whether mobile data is available |
| `RECEIVE_BOOT_COMPLETED` | Reset state after a reboot and remind you to start the service |

The optional Starter uses:

| Permission | Why |
|---|---|
| `INTERNET` | Connect to the phone's own debugging service on `127.0.0.1` (no other address) |
| `ACCESS_LOCAL_NETWORK` | Find the debugging service's port (mDNS on the phone) |
| `USE_BIOMETRIC` | Fingerprint or PIN before every start |
| `POST_NOTIFICATIONS` | Only while pairing, to type in the pairing code |
| `ACCESS_NETWORK_STATE` | Show "No Wi‑Fi connected" while the Starter is open (Wireless debugging needs Wi‑Fi) |

## Limitations

- After a phone reboot, the service has to be started again, from a PC or with the optional Starter.
  Android gives apps no way to keep shell rights across reboots without root.
- USB debugging has to stay on.
- The install and start scripts are for Windows.
- Trigger devices are recognised when they connect. A device that is already connected when you
  select it is picked up right away only if it is an audio or hands-free device (car stereo,
  headphones); others are recognised at their next connection.
- Not on Google Play or F-Droid. This is a sideloaded hobby project.

## Documentation

- [SPEC.md](SPEC.md): specification, architecture, protocol, threat model, design decisions
- [docs/M1-TEST.md](docs/M1-TEST.md): device test checklist
- [CHANGELOG.md](CHANGELOG.md): what changed in each release (from 0.8.0)

## How this project was made

PairSpot was built with AI assistance. The code, the scripts and the documentation were written by
an AI coding assistant (Claude by Anthropic, using Claude Code), directed by a human who set the
requirements and the security rules, made the design decisions, and tested every version on a real
phone. Commits made this way carry a `Co-Authored-By` line.

The security design and the code were reviewed carefully, but no independent audit has been done.
Read [SPEC.md](SPEC.md) and the [security section](#security) before you install it, and report
anything suspicious as described in [SECURITY.md](SECURITY.md).

## License

[MIT](LICENSE). Bundled AndroidX and Jetpack Compose libraries, and in the Starter BoringSSL and the
code written from AOSP adb, are under the Apache License 2.0, see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Acknowledgements

The Starter would not exist without [BoringSSL](https://boringssl.googlesource.com/boringssl) (SPAKE2
and AES-GCM for pairing) and the open source
[adb](https://android.googlesource.com/platform/packages/modules/adb/) of the Android Open Source
Project, from which its pairing and connection code was written.
