<div align="center">

# PairSpot

**Your phone's hotspot turns itself on when your car or headphones connect, and off again when they leave.**

[![Release](https://img.shields.io/github/v/release/christian1297/PairSpot?label=release)](../../releases/latest)
[![CI](../../actions/workflows/ci.yml/badge.svg)](../../actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
![Android 16 | 17](https://img.shields.io/badge/Android-16%20%7C%2017-3ddc84)
[![Built with AI](https://img.shields.io/badge/built%20with-AI%20assistance-8a63d2)](#how-this-project-was-made)

<img src="docs/hero.svg" width="100%" alt="A trigger device connects over Bluetooth and the hotspot turns on; it disconnects and the hotspot turns off again">

</div>

PairSpot does one job: when your phone connects over Bluetooth to a **trigger device** you choose,
such as a car stereo or headphones, it switches on the Wi-Fi hotspot. When the last trigger device
disconnects, it switches the hotspot off again.

It needs **no root, no Shizuku, no Device Owner and no accessibility service**. A tiny helper service
is started from a Windows PC over USB (ADB) after each phone reboot, or on the phone itself with the
optional [PairSpot Starter](#pairspot-starter-optional).

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/main.png" width="190" alt="Main screen"><br><sub>Status at a glance</sub></td>
    <td align="center"><img src="docs/screenshots/settings.png" width="190" alt="Settings"><br><sub>Settings and notifications</sub></td>
    <td align="center"><img src="docs/screenshots/triggers.png" width="190" alt="Choosing trigger devices"><br><sub>Choosing trigger devices</sub></td>
    <td align="center"><img src="docs/screenshots/howto.png" width="190" alt="How PairSpot works"><br><sub>Built-in explanation</sub></td>
  </tr>
</table>

## Features

- **Automatic on and off.** On when a trigger device connects; off about 40–70 s after the last one
  disconnects, so a short dropout does not interrupt the hotspot.
- **Leaves your own hotspot alone.** PairSpot only switches off a hotspot that PairSpot switched on.
- **Sensible conditions.** It does not switch on in airplane mode, with mobile data off, below an
  optional battery threshold, or while the phone is on Wi-Fi (unless you allow it).
- **Bluetooth off means hotspot off**, right away.
- **Battery friendly.** No background service, no wake locks, no polling while the hotspot is off.
  While PairSpot's hotspot runs, the battery level is checked every 10 minutes. Setup asks you to set
  battery usage to "Unrestricted" (optional): otherwise Android may delay switching off after you leave.
- **Quiet notifications.** Each kind can be turned off. The lock screen only shows "PairSpot", never
  device names.
- **Minimal permissions.** Bluetooth, notifications, network state and boot. No Internet, no location.
- English and German.

## How it works

```mermaid
flowchart LR
    BT["Trigger device<br>connects or disconnects"] --> APP
    subgraph Phone
        APP["<b>PairSpot app</b><br><i>normal app, no special rights</i><br>checks Wi-Fi, mobile data, battery"]
        D["<b>PairSpot service</b><br><i>shell user, started via ADB</i><br>only ON, OFF, STATUS"]
        T[Android tethering]
        APP -- "2-byte binder call" --> D
        D --> T
    end
    PC["Windows PC<br>start-daemon.cmd"] -. "after a reboot, over USB" .-> D
    ST["PairSpot Starter<br><i>optional</i>"] -. "or on the phone,<br>via Wireless debugging" .-> D

    classDef ev fill:#E3F0FA,stroke:#1E5AA8,color:#0B2F47
    classDef app fill:#1E5AA8,stroke:#123D75,color:#FFFFFF
    classDef out fill:#FFF3D6,stroke:#F0AE00,color:#3A2800
    classDef start fill:#F6F8FA,stroke:#8C9BA8,color:#33414D
    class BT ev
    class APP,D app
    class T out
    class PC,ST start
    style Phone fill:transparent,stroke:#8C9BA8,stroke-dasharray:4 4
```

The **app** reacts to Bluetooth, network and boot events and decides whether the hotspot should be on.
It has no special rights.

Switching the hotspot needs a permission that normal apps do not get. That is the job of the
**service** (the *daemon*), which runs as Android's shell user. It is loaded from the installed APK
and understands exactly three commands. It accepts them only from the PairSpot app with the signing
certificate it was started with. Details are in [SPEC.md](SPEC.md): architecture, protocol, threat
model and design decisions.

## Requirements

- A phone with **Android 16 or 17** (developed and tested on one Android 16 device).
- **Developer options → USB debugging on, and left on.** Turning it off stops the service.
- The hotspot set up once in Android's settings (name and password). PairSpot only switches it.
- A **Windows PC** with a USB data cable, for installing and after each reboot. Not needed with the
  [Starter](#pairspot-starter-optional).

## Installation

1. Download `pairspot-<version>-windows.zip` from the [latest release](../../releases/latest) and unpack it.
2. Put Google's [SDK Platform Tools](https://developer.android.com/tools/releases/platform-tools)
   folder `platform-tools` next to `install.cmd` (skip this if `adb` is on your PATH or an Android SDK
   is installed).
3. Enable **USB debugging**, connect the phone and allow the PC ("Always allow from this computer").
4. Double-click **`install.cmd`**. It checks the APK against `SHA256SUMS`, installs it and starts the
   service. With several phones connected, it asks which one to use.
5. Open PairSpot and follow the setup.

**After every reboot**, connect the phone and run **`start-daemon.cmd`** (PairSpot reminds you), or
use the Starter.

> **Updates:** every release is signed with a fresh throwaway key that is never stored. A new version
> therefore replaces the old one completely, and settings have to be set up again. `install.cmd` does
> this for you.

<details>
<summary><b>Verifying a release</b></summary>

Releases are built by GitHub Actions from the tagged commit and come with a signed build provenance
attestation. Check a download with the [GitHub CLI](https://cli.github.com/):

```powershell
gh attestation verify pairspot-<version>-windows.zip --repo christian1297/PairSpot
```

</details>

## PairSpot Starter (optional)

A second app in every release (`pairspot-starter-<version>.apk`) that starts the service on the phone
itself over *Wireless debugging*, so a reboot no longer needs the PC. Starting from the PC stays the
recommended way. USB debugging still has to stay on.

- **Install:** `install.cmd` asks whether to add it (`-Starter` / `-NoStarter` answer ahead). It only
  works with the PairSpot of the same release (same throwaway key).
- **Pair once:** tap *Pair* and follow the three steps; you type Android's pairing code into the
  Starter's notification. Android lists it as `pairspot-starter@phone`.
- **Start:** tap *Start service* and confirm with fingerprint or PIN. The phone has to be on Wi-Fi.
  If *Wireless debugging* is off, the Starter opens the setting and switches it off again afterwards;
  if it was already on, it stays on.
- **Expiry and updates:** Android forgets a pairing unused for 7 days, and every new release needs a
  new pairing. Remove the old `pairspot-starter@phone` entry in *Wireless debugging* then.

<details>
<summary><b>Installing without a PC</b></summary>

1. On the phone, download `pairspot-<version>.apk` and `pairspot-starter-<version>.apk` from the
   **same** [release](../../releases/latest) and install both, PairSpot first. Android and Play
   Protect ask you to confirm.
2. Enable **Developer options → USB debugging** (no cable needed).
3. Open the Starter, pair it and tap *Start service*. Then open PairSpot and follow the setup.

Without `install.cmd`, nothing checks the APKs against `SHA256SUMS`; do that yourself if you want to
(see *Verifying a release*). For an update, uninstall both apps first (Android refuses a different key),
then install the new ones; settings are lost and the Starter has to be paired again.

</details>

## Security

PairSpot gives a helper shell rights, so it is built defensively:

- **The service can do almost nothing:** hotspot on, off and status. No strings, paths, shell
  commands or code loading.
- **Only PairSpot can use it.** Every call is checked against the caller's kernel-supplied UID and
  the app's signing certificate, pinned at start. The app accepts the service's binder only from the
  shell user.
- **Only your APK gets shell rights.** The start script only starts the service from the APK that
  `install.cmd` installed, checked by SHA-256. An app someone else installed under the same name is
  refused.
- **It cleans up after itself.** Once PairSpot is uninstalled or replaced, the service refuses every
  call and exits; at the latest it is gone after a reboot.
- **Privacy:** no Internet permission, no telemetry, no location. Only the last event is kept, and
  logs contain no device addresses.

**The main residual risk is USB debugging itself.** Anyone with your unlocked phone or an authorised
PC gets a full ADB shell. Authorise only your own PCs, keep *Wireless debugging* off when you do not
need it, and revoke old USB debugging authorisations now and then.

<details>
<summary><b>Starter security</b></summary>

- **The key never leaves the phone.** It is created in the Android Keystore, cannot be exported, and
  is usable only for a few seconds after your fingerprint or PIN. Every pairing makes a fresh key.
- **It only starts PairSpot.** It sends a fixed command that starts the service from the installed
  PairSpot, after checking that PairSpot carries the same signing key and that the APK did not change
  between the check and the start (SHA-256).
- **It talks to this phone only**, on `127.0.0.1`, to the debugging service announced under the name
  recorded at pairing. Like adb on a PC, it does not check the service's certificate, so another app
  on the phone could pose as it. That app could not use the key (TLS 1.3 binds it to the connection),
  but it could make a start fail, keep *Wireless debugging* on, or make the Starter ask to pair again.
  A success is therefore only shown once PairSpot itself confirms the service.
- **Nothing runs in the background:** no service, no boot receiver, no alarms. Notifications only
  while pairing.
- **It cannot give itself ADB rights:** you switch on *Wireless debugging* and approve the pairing
  yourself. If you stop using it, delete the pairing in the Starter and in *Wireless debugging*.

</details>

<details>
<summary><b>Permissions</b></summary>

| PairSpot | Why |
|---|---|
| `BLUETOOTH_CONNECT` | Notice trigger devices connecting and list paired devices |
| `POST_NOTIFICATIONS` | Switch, hint and error notifications (each can be turned off) |
| `ACCESS_NETWORK_STATE` | Know whether the phone is on Wi-Fi and whether mobile data is available |
| `RECEIVE_BOOT_COMPLETED` | Reset state after a reboot and remind you to start the service |

| Starter | Why |
|---|---|
| `INTERNET` | Connect to the phone's own debugging service on `127.0.0.1` (no other address) |
| `ACCESS_LOCAL_NETWORK` | Find the debugging service's port (mDNS on the phone) |
| `USE_BIOMETRIC` | Fingerprint or PIN before every start |
| `POST_NOTIFICATIONS` | Only while pairing, to type in the pairing code |
| `ACCESS_NETWORK_STATE` | Show "No Wi‑Fi connected" (Wireless debugging needs Wi‑Fi) |

</details>

Found a vulnerability? See [SECURITY.md](SECURITY.md).

## Limitations

- After a reboot the service has to be started again: Android gives apps no way to keep shell rights
  across reboots without root.
- A trigger device that is already connected when you select it is picked up right away only if it
  is an audio or hands-free device; others at their next connection.
- Install and start scripts are for Windows only. Not on Google Play or F-Droid.

## Building from source

Needs Android Studio (for its JDK) and the Android SDK with platform 37.2, Build-Tools 37.0.0,
platform-tools, NDK 30.0.16248370 and CMake 4.1.2 (the last two for the Starter). The scripts find
JDK and SDK in Android Studio's default locations, or use `JAVA_HOME` and `ANDROID_HOME`.

```powershell
git submodule update --init --depth 1   # BoringSSL, pinned
.\build.cmd      # unit tests, release build, signing with a throwaway key -> dist\
.\install.cmd    # build, install on the connected phone, start the service
```

[`scripts/build.ps1`](scripts/build.ps1) creates the key with a random password, signs both APKs and
deletes it again.

## More

- [SPEC.md](SPEC.md): architecture, protocol, threat model and design decisions
- [CHANGELOG.md](CHANGELOG.md): changes per release (from 0.8.0) · [docs/M1-TEST.md](docs/M1-TEST.md): device test checklist

### How this project was made

PairSpot was built with AI assistance. The code, the scripts and the documentation were written by
an AI coding assistant (Claude by Anthropic, using Claude Code), directed by a human who set the
requirements and the security rules, made the design decisions, and tested every version on a real
phone. Commits made this way carry a `Co-Authored-By` line. The design and code were reviewed
carefully, but no independent audit has been done: read [SPEC.md](SPEC.md) and the
[security section](#security) before you install it.

### License and thanks

[MIT](LICENSE). AndroidX and Jetpack Compose, and in the Starter BoringSSL and the code written from
AOSP adb, are under the Apache License 2.0, see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
The Starter would not exist without [BoringSSL](https://boringssl.googlesource.com/boringssl) (SPAKE2
and AES-GCM for pairing) and the open source
[adb](https://android.googlesource.com/platform/packages/modules/adb/) of the Android Open Source Project.
