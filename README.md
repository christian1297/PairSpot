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
is started once from a Windows PC over USB (ADB), and again after each phone reboot.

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
- A **Windows PC** and a USB data cable, for installing and after each phone reboot.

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

### Verifying a release (optional)

Releases are built by GitHub Actions directly from the tagged commit. Each comes with a signed build
provenance attestation. With the [GitHub CLI](https://cli.github.com/) you can check that a download
was built from this repository:

```powershell
gh attestation verify pairspot-<version>-windows.zip --repo christian1297/PairSpot
```

## Building from source

Requirements: Android Studio (for its JDK) and the Android SDK with platform 37.2, Build-Tools 37.0.0
and platform-tools.

```powershell
.\build.cmd      # unit tests, release build, signing with a throwaway key -> dist\
.\install.cmd    # build, install on the connected phone, start the service
```

[`scripts/build.ps1`](scripts/build.ps1) creates a signing key with a random password, signs the APK
and deletes the key again. The scripts find the JDK and SDK in Android Studio's default locations,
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
you keep it on. Authorise only your own PCs, keep *Wireless debugging* off, and revoke old USB
debugging authorisations now and then.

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

## Limitations

- After a phone reboot, the service has to be started from a PC again. Android gives apps no way to
  keep shell rights across reboots without root.
- USB debugging has to stay on.
- The install and start scripts are for Windows.
- Trigger devices are recognised when they connect. A device that is already connected when you
  select it is picked up right away only if it is an audio or hands-free device (car stereo,
  headphones); others are recognised at their next connection.
- Not on Google Play or F-Droid. This is a sideloaded hobby project.

## Documentation

- [SPEC.md](SPEC.md): specification, architecture, protocol, threat model, design decisions
- [docs/M1-TEST.md](docs/M1-TEST.md): device test checklist

## How this project was made

PairSpot was built with AI assistance. The code, the scripts and the documentation were written by
an AI coding assistant (Claude by Anthropic, using Claude Code), directed by a human who set the
requirements and the security rules, made the design decisions, and tested every version on a real
phone. Commits made this way carry a `Co-Authored-By` line.

The security design and the code were reviewed carefully, but no independent audit has been done.
Read [SPEC.md](SPEC.md) and the [security section](#security) before you install it, and report
anything suspicious as described in [SECURITY.md](SECURITY.md).

## License

[MIT](LICENSE). Bundled AndroidX and Jetpack Compose libraries are under the Apache License 2.0, see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
