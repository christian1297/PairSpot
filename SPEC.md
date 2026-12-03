# PairSpot – Specification

| | |
|---|---|
| **Status** | v0.3 – approved 2026-12-03 (v0.2: added PoC-17; v0.3: IPC via Binder instead of socket, M0 results) |
| **Date** | 2026-12-03 |
| **Basis** | Project owner requirements + role interview (8 roles) |
| **Target device** | Test device (Android 16), Android 16 and 17 (minSdk 36, targetSdk 37, compileSdk 37.2) |
| **Package name** | `io.github.christian1297.pairspot` |

Marker: **[PoC-n]** = unverified assumption, checked in milestone M0/M1 (see section 6).

---

## 1. Goal, scope, non-goals

### 1.1 Goal
PairSpot automatically turns on the mobile Wi-Fi hotspot as soon as the phone connects via Bluetooth to a
**trigger device** chosen by the user, and turns it off again when the last trigger device has
disconnected – with near-zero idle power draw and minimal permissions. The app is generic
(no brand names; a car stereo is only mentioned as an example of a trigger device).

### 1.2 Scope (complete feature set)
| # | Feature | Milestone |
|---|---|---|
| F1 | Daemon with shell privileges: hotspot ON / OFF / STATUS | M0 |
| F2 | Selection of **multiple** trigger devices from the paired BT devices | M1 |
| F3 | Hotspot on when a trigger device connects | M1 |
| F4 | Hotspot off approx. 40–70 s after the **last** trigger device disconnects – **only if PairSpot turned it on** | M1 |
| F5 | 1 retry after 10 s on failure, then error notification | M1 |
| F6 | Wi-Fi behaviour via the setting "Switch on even on Wi-Fi" (default off). **Off:** if the phone is on **any** Wi-Fi network, the hotspot is not turned on; if Wi-Fi drops while a trigger device is connected, it is turned on afterwards. **On:** the hotspot is turned on anyway, and Android disconnects Wi-Fi in the process | M1 |
| F7 | Airplane mode: silently do nothing. Mobile data off: notice, hotspot stays off | M1 |
| F8 | Notifications in four kinds, each can be turned off (default on): switched on, switched off (both disappear after 1 minute), hints ("hotspot stays off"), errors | 0.7.0 |
| F9 | Notice after phone reboot: "Start the daemon from the PC" | M1 |
| F10 | Status display incl. "last event" (a single entry, overwritten) | M1 |
| F11 | Quick Settings tile: automation on/off + daemon status | M2 |
| F12 | Battery threshold: configurable (slider: off, 10–40 %), default off, no effect while charging. Checked once before turning on; while an own hotspot is running it is checked about every 10 minutes and the hotspot is turned off below the threshold (no automatic turning on again, no polling while the hotspot is off) | 0.7.0 |
| F13 | SSID whitelist instead of "any Wi-Fi" – only after the location permission question is resolved **[PoC-11]**, requires new approval | M2 |
| F14 | Languages English (default) + German | from M1 |

### 1.3 Non-goals
- No further triggers (NFC, Wi-Fi, time, location) and no further actions. The daemon stays limited to
  hotspot ON/OFF/STATUS – extensions only after explicit reassessment.
- No management of the hotspot SSID/password (the Android system configuration applies).
- No root, no Device Owner, no Shizuku, no accessibility services, no Wireless Debugging.
- **No semi-automatic fallback** (deliberately rejected): if the daemon is missing, there is only a notice.
- No foreground service, no polling, no persistent notification icon. (Bounded exceptions: the battery
  check every ~10 min while an own hotspot runs, and at most three re-checks while Wi-Fi holds it back, ADR-21.)
- No history log, no telemetry, no Internet permission.
- No Play Store / F-Droid. Distribution: personal use, sideload via ADB; source code and release builds on GitHub (ADR-25).
- No support for Android < 16 (minSdk 36). Testing happens only on the test device (Android 16).
- No home screen widgets.

### 1.4 Success criteria
- Hotspot is active **≤ 15 s** after BT connection in **≥ 19 of 20** cases (screen off, phone idle).
- No measurable additional idle power draw compared with "app not installed" (battery statistics over 24 h).
- A hotspot turned on manually by the user is never turned off by PairSpot.

---

## 2. Architecture

### 2.1 Components

| Component | Process / UID | Responsibility |
|---|---|---|
| **App** (`:app`, Kotlin, Compose) | normal app UID, no special privileges | Receive events, make decisions, UI, notifications |
| ├ `BtReceiver` | Manifest receiver | `ACTION_ACL_CONNECTED` / `ACTION_ACL_DISCONNECTED` |
| ├ `NetworkReceiver` | PendingIntent network callback | Cellular became the foreground network, i.e. Wi-Fi is gone (`registerNetworkCallback(…, PendingIntent)`, armed only while Wi-Fi blocks) **[PoC-11]** |
| ├ `BootReceiver` | Manifest receiver | `BOOT_COMPLETED`: reset state, remind to start the daemon |
| ├ `AlarmReceiver` | AlarmManager (inexact, `setAndAllowWhileIdle`) | Grace period expired, periodic battery check, re-arming the network watch, deferred re-evaluation (ADR-24) |
| ├ `Engine` | pure Kotlin, no Android dependency | State machine: inputs → actions (unit-testable) |
| ├ `DaemonBinderProvider` | exported ContentProvider | Accepts the daemon binder – **only from UID 2000** |
| ├ `DaemonClient` | – | Binder client (protocol from 2.5) |
| └ UI | Activity | Setup, status, settings |
| **Daemon** (`:daemon`, pure Java) | `app_process`, **shell UID 2000** | Start/stop tethering via `TetheringManager`, report status; hand its binder to the app (on start and after every start of the app process) |
| **PC scripts** (PowerShell + `.cmd`) | Windows | Build, install, start daemon |

### 2.2 Component diagram

```mermaid
flowchart LR
    subgraph PC["Windows PC"]
        S1["start-daemon.cmd / .ps1"]
        S2["install.cmd / .ps1"]
    end
    subgraph Phone["Phone (Android 16/17)"]
        subgraph App["PairSpot app (app UID, no special privileges)"]
            BT["BtReceiver"]
            NET["NetworkReceiver"]
            BOOT["BootReceiver"]
            ALARM["AlarmReceiver"]
            ENG["Engine (state machine)"]
            CLI["DaemonClient"]
            PRV["DaemonBinderProvider"]
            UI["UI / Notifications"]
        end
        subgraph D["Daemon (UID 2000, app_process)"]
            SRV["DaemonBinder"]
            UW["UidWatcher"]
            TM["TetheringManager"]
        end
        SYS["Android system (BT stack, Connectivity, Tethering)"]
    end
    S1 -- "adb shell: app_process from installed APK" --> D
    S2 -- "adb install" --> App
    SYS -- "ACL connected / disconnected" --> BT
    SYS -- "Wi-Fi gone" --> NET
    SYS -- "Boot" --> BOOT
    BT & NET & BOOT & ALARM --> ENG
    ENG --> CLI
    ENG --> UI
    UW -- "App process started" --> D
    D -- "ContentProvider.call: hand over binder (caller UID 2000)" --> PRV
    PRV --> CLI
    CLI -- "Binder transaction, 2-byte command" --> SRV
    SRV --> TM --> SYS
```

### 2.3 Data flow – normal case

```mermaid
sequenceDiagram
    participant BT as BT stack
    participant R as BtReceiver (app)
    participant E as Engine
    participant C as DaemonClient
    participant D as Daemon (UID 2000)
    participant T as TetheringManager

    BT->>R: ACL_CONNECTED (trigger device)
    R->>E: DeviceConnected(alias)
    E->>E: Automation on? Airplane mode? Data? Wi-Fi? Battery?
    Note over D,C: App process starts → daemon hands over binder via provider call (app checks UID 2000)
    E->>C: ON
    C->>D: Binder transaction
    D->>D: checks Binder.getCallingUid() = app UID + certificate
    D->>T: startTethering(WIFI)
    T-->>D: Success
    D-->>C: OK, hotspot=on, owned=yes
    C-->>E: Result
    E->>E: store last event, success message if enabled

    Note over BT,T: … drive …

    BT->>R: ACL_DISCONNECTED (last trigger device)
    R->>E: DeviceDisconnected
    E->>E: set grace alarm ≈40 s
    Note over E: Alarm fires, no device has returned
    E->>C: OFF
    C->>D: OFF
    D->>D: only if started by itself and continuously on since then
    D->>T: stopTethering(WIFI)
```

### 2.4 Daemon in detail
- **Start** (by `start-daemon.ps1`):
  1. Choose the phone: exactly one ready device is used; with several (or one still waiting for the
     USB-debugging confirmation) the script asks, `ANDROID_SERIAL` picks without asking.
  2. `pm path io.github.christian1297.pairspot` → determine the APK path; its SHA-256 must match the one
     `install.cmd` recorded, otherwise abort.
  3. Stop a running daemon (if any).
  4. `setsid nohup app_process -Djava.class.path=<APK> /system/bin --nice-name=pairspotd io.github.christian1297.pairspot.daemon.Main </dev/null >/dev/null 2>&1 &`
  5. Wait a few seconds, check the process via `ps`, print the result in plain language.
- **Initialisation in the daemon:**
  1. Determine its own APK from `java.class.path`; check that the path is under `/data/app/`
     (never `/sdcard` or similar), otherwise abort.
  2. The APK's package name must be `io.github.christian1297.pairspot`; remember the **SHA-256 of the APK's signing
     certificate** (pinning without a hard-coded hash – works with throwaway keys).
  3. Build a context using the FakeContext approach (as in scrcpy), obtain `TetheringManager` **[PoC-2 ✅]**.
  4. Register a UID observer (`ActivityManager.addOnUidImportanceListener`, threshold "cached").
  5. Hand the binder to the app: `IActivityManager.getContentProviderExternal` →
     `IContentProvider.call("deliverDaemonBinder", extras{binder})` – the same path as the shell command
     `content call`.
  6. `Looper.loop()` – blocks; binder calls run on the binder thread pool.
- **Binder hand-over:** on daemon start and every time the app process becomes active again after "gone"
  (the binder lives only in the app process). The app accepts it only if `Binder.getCallingUid() == 2000`;
  the client waits up to 5 s for the hand-over.
- **Per call:** `Binder.getCallingUid()` must match the current UID of `io.github.christian1297.pairspot`
  **and** the installed package must carry the pinned certificate, otherwise `SecurityException`.
  One transaction = one command; switch commands are serialised, status queries are answered at once.
- **Why no socket:** SELinux prevents a normal app from connecting to an abstract socket
  of the shell process (`EACCES`, PoC-17 ❌).
- **Ownership:** The daemon keeps a flag "started by me and continuously on since then"
  (via the tethering status callback). `OFF` takes effect **only** if this flag is set. This enforces
  "only turn off our own hotspot" in the privileged component, and it survives a restart of the app
  process. After a daemon restart, the conservative assumption "not owned" applies.
- **End:** The daemon runs until the phone reboots, until the start script replaces it – **or until adbd
  restarts**: it lives in adbd's cgroup (`/system/uid_0/pid_<adbd>`), and when adbd is stopped, init kills
  the whole cgroup. A shell process cannot leave the cgroup (verified).
  adbd restarts on: USB debugging off, Wireless Debugging on/off, reboot. An orphaned instance
  (app uninstalled) rejects every call.
- **Idle:** blocks in `Looper.loop()`, no timers, no polling. The UID observer receives
  system-wide importance changes as binder callbacks (low CPU load, measured: 0.22 s CPU in the first minutes).
- **Memory:** ≈ 58 MB PSS, of which ≈ 35 MB private (measured; RSS 150 MB incl. shared system pages).

### 2.5 Protocol (version 1)
Transport: one binder transaction (`FIRST_CALL_TRANSACTION`, interface token `io.github.christian1297.pairspot.IDaemon`),
payload as a byte array.

Request: **2 bytes** – `[protocol version=0x01][command]`

| Command | Value | Effect |
|---|---|---|
| STATUS | `0x01` | read only |
| ON | `0x02` | start WIFI tethering (idempotent) |
| OFF | `0x03` | stop WIFI tethering, only if "owned" (idempotent) |

Response: **4 bytes** – `[protocol version][result][hotspot state][flags]`

| Result | Meaning |
|---|---|
| `0x00` OK | executed, or was already in the target state |
| `0x01` NOT_OWNED | OFF rejected, hotspot not started by PairSpot |
| `0x02` RATE_LIMITED | last switching command < 3 s ago |
| `0x03` TETHER_ERROR | Android error (error code in the flags byte), e.g. provider check |
| `0x04` BAD_VERSION | unknown protocol version |
| `0x05` BAD_COMMAND | unknown command |

Hotspot state: `0` off, `2` on. Flags bit 0: "owned".

Any other input (length, content) → exception without a response. No strings, no paths, no shell exec,
no dynamic code loading.

### 2.6 State machine (Engine)
**Persistent state (app-private storage):** selected trigger devices (MAC + alias), set of currently
connected trigger devices, automation on/off, settings, last event.

**Inputs:** BT connected/disconnected · Wi-Fi available/lost · grace alarm · boot · automation on/off ·
app/tile start (status query).

**Rules:**
1. **Turn on** if: automation on ∧ ≥ 1 trigger device connected ∧ no airplane mode ∧ mobile data on
   ∧ no Wi-Fi connected ∧ (battery threshold off ∨ charging ∨ battery ≥ threshold).
2. Failure (daemon unreachable or TETHER_ERROR) → **one** retry after 10 s within the
   `goAsync()` window **[PoC-10]**, then error notification. Every event has a time budget of 55 s from
   its arrival (ADR-24); a switch that no longer fits is deferred via an alarm instead of being cut off.
3. Hotspot already on (manually) → do nothing.
4. Last trigger device disconnected → set an inexact alarm (40 s requested, ≈ 40–70 s, ADR-22). A trigger device returns → cancel the
   alarm. Alarm fires → `OFF` (the daemon decides about ownership). In Doze the alarm may arrive later;
   Android's own hotspot timeout remains the safety net.
5. Wi-Fi connected while our own hotspot is running → **do nothing** (no flapping).
6. Wi-Fi lost while a trigger device is connected and the hotspot is off → evaluate rule 1.
7. Boot → clear the "connected" set and show a notice that the daemon must be started again (it never survives a reboot).
8. Battery threshold changed → only adjust the battery watch; switching on again only if the battery
   threshold was what held the hotspot back (likewise for "switch on even on Wi-Fi"). A hotspot switched
   off by hand stays off.
9. Automation off → no turning on. A hotspot started by PairSpot is still turned off after disconnecting
   (clean-up; a foreign hotspot remains untouched as always).
10. Airplane mode → silently nothing. Mobile data off → notice "Mobile data off – hotspot not turned on".
11. Bluetooth on the phone turned off → all devices count as disconnected, our own hotspot goes off immediately
    (without grace period). Detected via adapter and profile events (A2DP, hands-free) and on every further event;
    Android does not report the ACL disconnect when Bluetooth is turned off (M1 device test).

### 2.7 App permissions (complete)
| Permission | Type | Purpose |
|---|---|---|
| `BLUETOOTH_CONNECT` | runtime | Receive ACL broadcasts, list paired devices |
| `POST_NOTIFICATIONS` | runtime | Notices and errors |
| `ACCESS_NETWORK_STATE` | normal | Wi-Fi block, detect mobile data **[PoC-13]** |
| `RECEIVE_BOOT_COMPLETED` | normal | Reboot notice |

**Not** required: Internet, location, exact alarms, foreground service, battery optimisation exemption (only if
[PoC-5] forces it – then new approval required).

---

## 3. Security concept

### 3.1 Protection goals
1. No foreign code and no foreign app can trigger privileged actions through PairSpot.
2. The privileged part can do nothing but hotspot on/off/status.
3. No movement profile can be derived from the app's data.

### 3.2 Threat model

| # | Threat | Attacker | Countermeasure | Residual risk |
|---|---|---|---|---|
| T1 | A foreign app calls the daemon binder (e.g. because it obtains it) | Malicious app on the phone | `Binder.getCallingUid()` (from the kernel) + package/certificate check on every call | low |
| T2 | A foreign app slips the PairSpot app a fake "daemon" binder | Malicious app | Provider accepts the binder only from UID 2000 (kernel UID, cannot be forged) | low – only someone who already has ADB access has UID 2000 |
| T10 | Abuse of the exported provider | Malicious app | `call()` rejects everything except UID 2000; `query/insert/…` return nothing | very low |
| T3 | Replacement of the daemon code | Malicious app / attacker with file access | Load only from `/data/app/…` of the installed, signed APK; path check in the daemon | low |
| T4 | Injected app update with manipulated daemon | Whoever holds the signing key | **Throwaway key per build** – no key exists that could be stolen | very low |
| T5 | Uninstall + fake package with the same name | Attacker with ADB or user interaction | Start script starts the daemon only from the APK whose SHA-256 `install.cmd` recorded; certificate pinning to the APK the daemon was loaded from; daemon exits when the package disappears or changes | very low |
| T6 | Protocol abuse (fuzzing, flooding) | Malicious app (already fails at T1) | Fixed lengths, whitelisted commands, 1 command/transaction, switch commands serialised, 3 s rate limit | low |
| T7 | **Physical access + active USB debugging** | Person with the unlocked phone or an authorised PC | USB debugging must stay on (daemon dies with adbd, PoC-6); Wireless Debugging stays off; authorise only your own PCs, revoke authorisations occasionally | **medium – largest residual risk, deliberately accepted** |
| T8 | Movement profile from logs | Apps with log access, ADB | No history, only "last event" in private storage, logcat without device data | low |
| T9 | Hotspot as an entry point into the phone | Devices within radio range | Android hotspot configuration (WPA2/WPA3, password) – outside PairSpot | same as without the app |

### 3.3 Logging
- **App:** only "last event" (time, device alias, action, result/error code), overwritten.
  No MAC addresses in the log. Trigger device MACs are stored only in the app settings (functionally required).
- **Daemon:** logcat tag `PairSpotD`, only start, end, rejected connection (without details), error codes.
- Debug builds may log more verbosely, but also without MACs.

### 3.4 Signing
- The build script creates a new key per build, signs the APK and deletes the key. Releases are built the
  same way by GitHub Actions (ADR-25); the key exists only during the run.
- Consequence: every update = uninstall + reinstall (settings and permissions are lost,
  the daemon is restarted). The `install` script does this in one pass.
- No key files, `local.properties` or build outputs in the Git repository.

### 3.5 In case of compromise
- Suspected abuse: reboot the phone (daemon gone), uninstall the app, revoke USB debugging authorisations
  in the developer options.
- Maximum damage from a takeover of the daemon protocol: turning the hotspot on/off (battery, data volume).
- Maximum damage from a takeover of the ADB authorisation: full shell – **independent of PairSpot**, but made
  permanently necessary by PairSpot → see T7.

---

## 4. UX flow

### 4.1 Principles
Material 3 with dynamic colours (Material You), automatic dark mode, English + German, texts understandable
for non-developers, no unexplained jargon in error messages.

### 4.2 Setup (first launch)
1. **Welcome:** what the app does, and that a PC script is needed after every reboot.
2. **Bluetooth permission** (with explanation beforehand).
3. **Choose trigger devices:** list of paired devices (name), multiple selection. Empty list → notice "Pair the
   device in the Bluetooth settings first".
4. **Notification permission** (with explanation).
5. **Start the daemon:** instructions "Connect the USB cable, double-click `start-daemon.cmd`", live status that
   switches to "running". Notice: "USB debugging must stay on."
6. **Done.**

### 4.3 Main screen
- Status card: automation (switch) · daemon (running / missing / outdated) · hotspot (on / off, "by PairSpot")
- Trigger devices (edit)
- Last event, e.g. "Today 07:42 – *Device A* connected – hotspot turned on"
- Settings: allow switching on while on Wi-Fi · battery threshold
- Notifications: one switch each for switched on, switched off, hints ("hotspot stays off") and errors
- Switch manually (on/off) · in-app help page ("How PairSpot works") · open source licenses · version

### 4.4 Notifications
| Channel | Importance | Content |
|---|---|---|
| Problems | high | "Hotspot could not be turned on: service not running. Please run `start-daemon` on the PC." · "… rejected by the mobile carrier" · "Service outdated – please restart" |
| Notices (switch "stays off") | normal | After reboot: "PairSpot service not active – please start it from the PC" · "Mobile data off – hotspot not turned on" · "Battery below X % – hotspot not turned on" |
| Switched on | low | "Hotspot switched on for <device>", disappears after 1 minute |
| Switched off | low | "Hotspot switched off, <device> disconnected / Bluetooth is off / battery below X %", disappears after 1 minute |

Each kind (switched on, switched off, hints, errors) can be turned off separately in the app.

### 4.5 Quick Settings tile (M2)
Tap: automation on/off. Subtitle: "Active" / "Paused" / "Service missing". Status is queried only while
the Quick Settings panel is open.

### 4.6 Error cases (selection)
| Situation | Behaviour |
|---|---|
| Daemon missing on connect | 1 retry after 10 s, then problem notification (without a semi-automatic action) |
| Daemon protocol version does not match | Status card "outdated", notification on connect |
| Daemon rejects the app (certificate/UID mismatch, e.g. after reinstall) | same as "outdated": the service must be restarted via ADB |
| Binder hand-over does not come from UID 2000 | Provider ignores it (no binder, hence "service not running") |
| Trigger device no longer paired | marked in the list, stays stored until removed |

---

## 5. Technical decisions (ADR short form)

| ADR | Decision | Rationale | Rejected |
|---|---|---|---|
| 01 | Own shell-UID daemon via `app_process` | only way without root/Device Owner/Shizuku/accessibility | Shizuku (too powerful), accessibility, root, Device Owner |
| 02 | BT detection via manifest receiver `ACL_CONNECTED/DISCONNECTED` | simple, event-based, exempt from implicit broadcast limits | CompanionDeviceManager (only comparison in the PoC [PoC-8]) |
| 03 | minSdk 36, targetSdk = latest stable SDK | `startTethering(TetheringRequest, …)` public only from API 36 | minSdk 30 + reflection |
| 04 | App in Kotlin + Jetpack Compose (Material 3) | standard, Material You included | Views, Java |
| 05 | Daemon as separate Gradle module `:daemon` in pure Java, without Kotlin stdlib/AndroidX | minimal code in the privileged process, reviewable separately | Kotlin daemon, daemon inside the app module |
| 06 | **Binder** (v0.3): daemon hands over its binder via a ContentProvider call, kernel UID check on both sides, 2-byte protocol as byte array | abstract socket blocked by SELinux (PoC-17); same approach as Shizuku, kernel provides UIDs that cannot be forged | abstract socket (blocked), TCP localhost (Internet permission, UID cannot be checked cleanly) |
| 07 | Hotspot ownership tracked in the daemon | robust against app process death, rule lives in the privileged component | flag only in the app |
| 08 | Throwaway signing key per build + certificate pinning to its own APK | no key management, no keys that can be stolen | permanent keystore |
| 09 | No log, only "last event" | diagnostics without a movement profile | ring log, logcat only |
| 10 | Grace period via inexact alarm (see ADR-22); retry within `goAsync()` | no additional permission, no service | exact alarms (`SCHEDULE_EXACT_ALARM`), WorkManager |
| 11 | Wi-Fi block initially "any Wi-Fi" | only `ACCESS_NETWORK_STATE`, no location permission | SSID whitelist in the MVP, SSID via daemon |
| 12 | No foreground service, no up-front battery exemption | minimal consumption, minimal permissions | exemption "just in case" |
| 13 | PC scripts in PowerShell + `.cmd` launchers | error handling, double-click | batch, Bash |
| 14 | Build via `gradlew` with the JDK from a current Android Studio | reproducible via CLI, Studio for reading/debugging | separate JDK, Studio only |
| 15 | Local Git from M0, GitHub for publication (fresh history) | open-source ready without private history | GitHub immediately, no Git |
| 16 | No semi-automatic fallback | deliberate user decision | fallback action in the notification |
| 17 | UID observation via `ActivityManager.addOnUidImportanceListener` + `java.lang.reflect.Proxy` | the framework builds the version-dependent `IUidObserver` itself → more robust for Android 17 | own `IUidObserver` stubs |
| 18 | USB debugging stays on permanently (confirmed by PoC-6) | the daemon lives in adbd's cgroup and dies with it (cannot be avoided without root) | turn off debugging after start |
| 19 | Tooling from M1: AGP 9.5.3, Gradle 9.9.1, built-in Kotlin (Compose plugin 2.4.21), Build-Tools 37.0.0, compileSdk 37.2; automatic SDK download off | Android 16 **and** 17 as targets; Studio 2026.2 ships JBR 25, which cannot run Gradle 8.13; Compose 1.13 requires compileSdk ≥ 37.1 | AGP 8.13 + separate JDK 17 (no API 37) |
| 20 | Retry after 10 s only if it still fits into the event's time budget (ADR-24); query STATUS before turning on | stay within the goAsync window (≈ 60 s) [PoC-10]; hotspot already running → no action, no message (also prevents a loop caused by Wi-Fi dropping when the hotspot turns on) | retry via alarm |
| 21 | Wi-Fi loss via `registerNetworkCallback(PendingIntent)` on cellular + `NET_CAPABILITY_FOREGROUND`, armed only while a trigger device is connected and Wi-Fi is blocking | the PendingIntent variant only reports "available"; M1 device test: it fires **once** and is removed by the system 5 s later → arm it deliberately, if it fires while Wi-Fi still counts as connected (usually the handover itself, when both networks are briefly up or Wi-Fi is weak but not yet gone; rarely another app holding cellular), re-arm after 15 s, 1 min and 5 min, then wait for the next Bluetooth or settings event (device test 0.7.2: a flat 5 min delay switched on only ≈ 7 min after leaving Wi-Fi); a timer-free variant would need the daemon to report network changes, deliberately not done [PoC-11] | check only on the BT event |
| 22 | Grace timer inexact without additional permission, 40 s requested → ≈ 40–70 s (M1 device test: 60 s resulted in up to 105 s) | no new permission (decided by the user on 2026-12-03) | `USE_EXACT_ALARM` for exactly 60 s |
| 23 | Boot notice only when `Settings.Global.BOOT_COUNT` has changed | Android 15+ also sends BOOT_COMPLETED after the app was force-stopped | uptime threshold |
| 24 | Time budget per event: 55 s from arrival (not from the start on the single controller thread). Before each switch the worst case (daemon timeouts plus binder wait) is checked against the remaining budget; if it does not fit, ON is deferred via a one-shot 15 s re-evaluation alarm, OFF via the grace alarm, the battery stop via the battery alarm | an event queued behind a long switch-on must not overrun the receiver's goAsync window, after which Android may kill the process mid-switch | cut the work off (state unclear), a foreground service |
| 25 | Releases built by GitHub Actions from the tag, signed with a throwaway key created during the run, published as a draft with SHA256SUMS and a build provenance attestation; actions pinned to commit SHAs | anyone can check that a download was built from the public source; no signing secret in the repository or in GitHub secrets | permanent release key (updates without data loss, but a key that can be lost or stolen) |

---

## 6. Unverified assumptions → PoC plan

| PoC | Assumption | Check | Milestone | On failure |
|---|---|---|---|---|
| 1 | Shell UID has `TETHER_PRIVILEGED` on the vendor build | `dumpsys package com.android.shell` / call without SecurityException | M0 | **Abort criterion** |
| 2 | `TetheringManager` can be used from `app_process` (FakeContext) | Daemon in one-shot mode `--once on/off/status` | M0 | Alternative paths (binder `ITetheringConnector`) within the research budget |
| 3 | Provider entitlement check does not block | Hotspot on via daemon, Internet on the client | M0 | **Abort criterion** |
| 4 | Daemon survives unplugging the cable, screen off, Doze, the vendor's battery saver | Start daemon, leave it for 24 h, `ps` + test switch | M0 | Test `setsid`/start variants |
| 5 | ACL broadcasts arrive despite the vendor's battery management | 20 connections with screen off, with/without the vendor's battery saver | M1 | Battery exemption (approval required) or CDM |
| 6 | Daemon survives turning off USB debugging / developer options | Turn off after start, test switch | M0 | USB debugging stays on (T7 documented) |
| 7 | Test device connects to the hotspot automatically | Practical test | M1 | documentation only |
| 8 | CDM presence works with classic BT | Comparison with ACL | M1 (optional) | stay with ACL |
| 9 | Low-memory killer spares the daemon | Check `oom_score_adj`, create memory pressure | M0 | restart detection if needed |
| 10 | `goAsync()` window is long enough for a retry after 10 s | Provoke the error case (daemon stopped) | M1 | Retry via alarm (delayed) |
| 11 | Network callback via PendingIntent is delivered in the background | Leave Wi-Fi with the screen off | M1 | Drop the Wi-Fi block or check only on the BT event |
| 12 | The test device can run Wi-Fi client and hotspot at the same time | Observe | M1 | documentation only |
| 13 | "Mobile data off" can be detected with `ACCESS_NETWORK_STATE` | API test | M1 | Drop the check, evaluate the daemon error code |
| 14 | `ACL_DISCONNECTED` also arrives on BT off / airplane mode | Test | M1 | additionally evaluate the BT adapter state |
| 15 | Daemon keeps working with old code after an app update, but rejects after a reinstall | Walk through an update | M1 | documentation only |
| 16 | Android developer verification still allows ADB installation (according to Google, yes) | Watch with Android updates | ongoing | – |
| 17 | SELinux allows a normal app (`untrusted_app`) to connect to the abstract socket of a shell process (`connectto`, MLS categories) | M0 test app: "Query status", on failure search logcat for `avc: denied` | M0 | Switch IPC to binder (daemon hands its binder to the app, UID check via `Binder.getCallingUid()`) – SPEC change, approval required |

### 6.1 M0 results (2026-12-03, test device, Android 16, security patch 2026-11-01)

| PoC | Result | Finding |
|---|---|---|
| 1 | ✅ | `TETHER_PRIVILEGED: granted=true` for the shell |
| 2 | ✅ | Hotspot on/off/status via `app_process` + FakeContext; hotspot stays on after the process exits |
| 3 | ✅ | Client has Internet, no provider block |
| 4 | ✅ | Survives unplugging the cable, screen off/standby and the vendor's battery saver (dies only when adbd restarts, see PoC-6) |
| 6 | ❌ | USB debugging off → adbd stops → daemon terminated (lives in adbd's cgroup); same when toggling Wireless Debugging |
| 9 | ✅ | `oom_score_adj -1000` (inherited from adbd) |
| 12 | ❌ | Turning the hotspot on disconnects Wi-Fi (no simultaneous operation) |
| 17 | ❌ socket / ✅ binder | Socket: `EACCES` due to SELinux. Binder: hand-over, re-hand-over after process start, ownership, rate limit all work |

**Research budget if PoC 1–3 fail:** at most 1–2 sessions for alternatives. After that, the project owner decides
between a purely semi-automatic app and stopping the project (**deliberately deferred**).

---

## 7. Test plan

### 7.1 Automated tests (JVM, without a phone)
- **Engine:** all rules from 2.6, in particular multiple trigger devices, grace period cancellation, hotspot
  manually on, Wi-Fi changes, airplane mode, data off, automation off, boot reset, Bluetooth off, battery threshold.
- **Protocol:** encoding/decoding, wrong length, unknown version/command, timeout.
- **Daemon logic without Android:** rate limit, ownership flag, access decision (UID/certificate as input).

### 7.2 Device checklist (test device, Android 16)
Neutral trigger: a second BT device (e.g. headphones); practical test with the car.

| # | Case | Acceptance criterion |
|---|---|---|
| G1 | Trigger device connects, screen off | Hotspot on within ≤ 15 s, 19/20 |
| G2 | Disconnect, no reconnect | Hotspot off after ≈ 40–70 s (Doze: later) |
| G3 | Disconnect + reconnect within 40 s | Hotspot stays on continuously |
| G4 | Two trigger devices, one disconnects | Hotspot stays on |
| G5 | Rapid connect/disconnect (5× in 30 s) | No crash, final state correct, rate limit applies |
| G6 | Hotspot manually on beforehand, trigger device connects/disconnects | Hotspot stays on, never turned off |
| G7 | Non-selected BT device connects | No action |
| G8 | Phone on Wi-Fi, trigger device connects | Hotspot stays off |
| G9 | Then leave Wi-Fi | Hotspot on ≤ 15 s after Wi-Fi loss |
| G21 | Setting "Switch on even on Wi-Fi" on, phone on Wi-Fi, trigger device connects | Hotspot on, Wi-Fi disconnected; after turning off, Wi-Fi reconnects |
| G10 | Own hotspot on, phone joins a Wi-Fi network | Hotspot stays on |
| G11 | Airplane mode (BT on), trigger device connects | No action, no message |
| G12 | Mobile data off | Notice, hotspot off |
| G13 | Daemon not started | Problem notification after retry |
| G14 | Phone reboot | Notice notification after boot |
| G15 | App update while the daemon is running | Daemon rejects the new app or status "outdated"; the script fixes it |
| G16 | Foreign app calls the daemon binder (test APK) | Rejected, logcat entry without details |
| G17 | Unplug cable, 24 h standby, vendor's battery saver on | Daemon alive, G1 fulfilled |
| G18 | USB debugging off after start [PoC-6] | Daemon ends (adbd cgroup, ADR-18); app shows "service not running" |
| G19 | Idle consumption over 24 h | No measurable additional consumption |
| G20 | No cellular network (dead zone) | Error notification with an understandable reason |

---

## 8. Milestones

### M0 – Proof of concept
- Project skeleton (Gradle, modules `:app` minimal, `:daemon`), local Git repo, `.gitignore`.
- Daemon with one-shot mode `--once on|off|status` and server mode (socket + access check).
- Scripts: `build`, `install` (throwaway key), `start-daemon`, `daemon-test` (removed after M0, as was the one-shot mode).
- Instructions: update Android Studio, Build-Tools 36, cmdline-tools.
- **Checks:** PoC 1, 2, 3, 4, 6, 9, 17.
- **Acceptance:** hotspot on/off via script, client has Internet, daemon survives unplugging the cable.
- → **Stop: device test by the project owner.** – **Done 2026-12-03:** accepted with binder IPC (results in 6.1).

### M1 – MVP
- F2–F10, F14: setup, BT detection, Engine, DaemonClient, notifications, boot notice,
  Wi-Fi block, grace period, retry, last event.
- Unit tests for Engine/protocol.
- **Checks:** PoC 5, 7, 8 (optional), 10–15.
- **Acceptance:** device checklist G1–G20.
- → **Stop: device test by the project owner.** – **Status 2026-12-03:** 0.4.1-m1 tested on the device, everything OK except battery (G17/G19, still open). 0.5.0-m1: new UI, review fixes (ownership only once the Wi-Fi interface is visible, rejection → "outdated", re-arming with wake-up, force-stop detection, notice about app hibernation), 30 unit tests. 0.7.0: battery threshold also while running (checked about every 10 min, only while an own hotspot is on), Bluetooth off → hotspot off, notifications selectable per kind, in-app help and license pages.

### M2+ – Convenience
- F11 Quick Settings tile.
- F13 SSID whitelist – only after separate approval of the location permission it would then require.
- Publication on GitHub: done (README, license, package name `io.github.christian1297.pairspot`).

---

## 9. Deliberately deferred decisions
1. How to proceed once the research budget is exhausted, if PoC 1–3 fail (semi-automatic app or stop).
2. ~~Final package name~~ – decided: `io.github.christian1297.pairspot`.
