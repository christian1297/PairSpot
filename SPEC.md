# PairSpot – Specification

| | |
|---|---|
| **Status** | v0.4.2 – v0.4 approved 2026-12-08; v0.4.2: service status via PairSpot provider, S1 done, S2 implemented (owner decision 2026-12-08); v0.4.1: S0 results, pairing code via notification (owner decision 2026-12-08), no Conscrypt library (v0.2: added PoC-17; v0.3: IPC via Binder instead of socket, M0 results – approved 2026-12-03; v0.4: optional Starter app, correction of the Wireless Debugging finding) |
| **Date** | 2026-12-08 |
| **Basis** | Project owner requirements + role interview (8 roles); v0.4: owner decisions 2026-12-08, independent security/app review, device tests PoC-18 to PoC-22 |
| **Target device** | Test device (Android 16), Android 16 and 17 (minSdk 36, targetSdk 37, compileSdk 37.2) |
| **Package names** | `io.github.christian1297.pairspot` (app + daemon), `io.github.christian1297.pairspot.starter` (optional Starter, v0.4) |

Marker: **[PoC-n]** = unverified assumption, checked in milestone M0/M1/S0 (see section 6).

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
| F15 | **Optional Starter app** (separate APK): starts the daemon on the phone itself over Wireless Debugging, without a PC. The PC script stays the normal, recommended way (section 2.8) | S0–S2 |

### 1.3 Non-goals
- No further triggers (NFC, Wi-Fi, time, location) and no further actions. The daemon stays limited to
  hotspot ON/OFF/STATUS – extensions only after explicit reassessment.
- No management of the hotspot SSID/password (the Android system configuration applies).
- No root, no Device Owner, no Shizuku, no accessibility services.
- No permanent Wireless Debugging. Exception (v0.4): the optional Starter uses it for a few seconds
  to start the daemon; the **user** always switches it on, the Starter switches it off again (2.8).
  The PairSpot app itself never uses Wireless Debugging.
- No notifications in the Starter except the pairing-code entry while pairing (ADR-31); PairSpot's
  notifications stay unchanged by the Starter (v0.4).
- **No semi-automatic fallback** (deliberately rejected): if the daemon is missing, there is only a notice.
- No foreground service, no polling, no persistent notification icon. (Bounded exceptions: the battery
  check every ~10 min while an own hotspot runs, and at most three re-checks while Wi-Fi holds it back, ADR-21.)
- No history log, no telemetry, no Internet permission.
- No Play Store / F-Droid. Distribution: personal use, sideload via ADB; source code and release builds on GitHub (ADR-25).
  v0.4: both APKs may also be installed directly on the phone (without a PC); Android's developer
  verification for such installs is deliberately left out of scope for now (PoC-16).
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
| ├ `DaemonBinderProvider` | exported ContentProvider | Accepts the daemon binder – **only from UID 2000**; answers the Starter (same signing key) whether the service runs (one boolean, ping of the daemon binder) |
| ├ `DaemonClient` | – | Binder client (protocol from 2.5) |
| └ UI | Activity | Setup, status, settings |
| **Daemon** (`:daemon`, pure Java) | `app_process`, **shell UID 2000** | Start/stop tethering via `TetheringManager`, report status; hand its binder to the app (on start and after every start of the app process) |
| **PC scripts** (PowerShell + `.cmd`) | Windows | Build, install, start daemon – **the normal way** |
| **Starter** (`:starter`, Kotlin, Compose, optional, v0.4) | separate app UID; INTERNET only for `127.0.0.1` | Alternative to `start-daemon`: pair once with Wireless Debugging, then start the daemon via a local ADB connection after user authentication (2.8) |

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
  adbd restarts or stops on: USB debugging off, reboot. **Correction v0.4 (PoC-18):** with USB
  debugging on, switching Wireless Debugging on or off and losing Wi-Fi do **not** restart adbd – adbd only
  starts/stops its TLS server; the daemon survives (also when it was started over Wireless Debugging).
  An orphaned instance (app uninstalled) rejects every call.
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

**Not** required: Internet, location, exact alarms, foreground service.

**Recommended, not a permission (0.9.1, ADR-33):** battery usage "Unrestricted" for PairSpot. The user
sets it in the system settings (setup step, can be skipped; warning on the main screen while missing);
the app only checks `isIgnoringBatteryOptimizations`.

### 2.8 Optional Starter (v0.4)

#### 2.8.1 Role and principles
- **The PC script stays the normal, recommended way** to start the daemon. The Starter is an optional
  alternative for starting without a PC; PairSpot works unchanged without it.
- **The Starter cannot give itself shell rights on its own.** It needs both: Wireless Debugging switched on
  **by the user**, and a user authentication (biometrics or device PIN) directly before each start.
  It never switches Wireless Debugging on.
- **Fixed command list, no generic shell channel** (2.8.4). The Starter does not talk to the daemon; the
  daemon, its protocol and its access checks stay exactly as in 2.4/2.5.
- **No background work, a notification only while pairing:** no boot receiver, no service, no alarms. The
  start happens while the Starter is in the foreground. The only notification is the pairing-code entry
  (2.8.3), shown while the user pairs and removed afterwards (ADR-31, changed 2026-12-08). PairSpot's
  notifications (incl. the boot notice) stay unchanged.
- **Minimal surface:** only the launcher activity is exported; the pairing receiver is not exported (reached
  only through the Starter's own notification); no intents from other apps are accepted.
- **Service status (v0.4.2, owner decision 2026-12-08):** the Starter shows whether the daemon runs and then
  offers "Restart service". It cannot see the daemon itself (other apps' processes are hidden), so it asks
  PairSpot's existing provider (`call("daemonStatus")`). PairSpot answers only the Starter package with the
  same signing certificate (`checkSignatures`), with one boolean: whether the daemon binder answers a ping
  (`isBinderAlive` stays true after the daemon died, because no death recipient is linked). No new
  permission, no new daemon function.
- Kotlin + Compose (Material 3, like the app), English + German, minSdk 36, targetSdk 37.

#### 2.8.2 Prerequisites (shown in the Starter and the README)
- USB debugging stays on (unchanged, T7). Without it, adbd stops together with Wireless Debugging and the
  daemon dies (ADR-18).
- The phone is connected to a Wi-Fi network: Android allows Wireless Debugging only on Wi-Fi (on the first
  use in a network, Android asks whether to trust it). Starting while out and about is therefore not possible;
  the PC script remains the fallback.
- Recommended: the developer quick settings tile "Wireless debugging" for switching it on quickly.

#### 2.8.3 Flows
**Pairing (once; again after every update and after the authorisation expired, 2.8.6):**
1. The Starter explains the steps, shows the pairing notification with an inline text field ("Enter code")
   and opens the developer options scrolled to Wireless Debugging (`ACTION_APPLICATION_DEVELOPMENT_SETTINGS`
   + `:settings:fragment_args_key = toggle_adb_wireless`, with `FLAG_ACTIVITY_CLEAR_TASK` so an open Settings task is restarted and the target is honoured; the page itself cannot be opened directly, PoC-24).
2. The user taps "Pair device with pairing code" and types the 6-digit code into the notification; Android's
   pairing dialog stays open meanwhile (PoC-25). Needs the notification permission, asked for only here.
3. A non-exported receiver (`goAsync`) finds the pairing service via mDNS (`_adb-tls-pairing._tcp`), takes
   **only the port** and connects to `127.0.0.1` (PoC-22).
4. SPAKE2 pairing (AOSP protocol) over TLS 1.3 with a throwaway Keystore key (deleted afterwards). The Starter
   sends the public key of its ADB key (2.8.5), stores the device GUID that adbd returns and updates the
   notification ("Paired" / error with retry); the notification disappears when the user returns.

**Start (after each reboot):**
1. The user opens the Starter and taps "Start service". The Starter shows whether Wireless Debugging is on,
   whether pairing is valid and whether a matching PairSpot is installed (2.8.4).
2. Wireless Debugging off → the Starter asks the user to switch it on (button to the settings, hint about the
   tile) and waits in the foreground, observing `Settings.Global.adb_wifi_enabled`. It remembers that
   Wireless Debugging was off at the start of this operation. The Starter has no Wi-Fi check of its own (it would
   need `ACCESS_NETWORK_STATE`); the request says that Wireless Debugging needs Wi-Fi and names the PC script
   as the fallback, and "not reachable" after the search says the same (SG5).
3. Biometric prompt (`BIOMETRIC_STRONG | DEVICE_CREDENTIAL`). Only after success is the key usable (15 s).
4. mDNS `_adb-tls-connect._tcp`: only instances named exactly like the pinned GUID or `<GUID> (n)` are
   accepted, only their ports are used, the connection goes to `127.0.0.1`. mdnsd may still list stale records
   of earlier sessions (PoC-22), so all candidate ports are tried until one answers. (Discovery runs before
   the biometric prompt, so the 15 s window is used only for the connection.)
5. ADB connection (CNXN → STLS → TLS 1.3 with client authentication by the Keystore key; PoC-21).
6. Fixed commands C1–C4 (2.8.4).
7. If Wireless Debugging was off at step 2: switch it off again (C4). If it was already on (e.g. an Android
   Studio session), leave it on and show a hint.
8. Result in plain language, plus a button "Open PairSpot", whose status card is the authoritative check that
   the daemon is running and reachable.

#### 2.8.4 Trust binding and command list
- **Which PairSpot is started:** Starter and PairSpot are signed in the same build with the same throwaway key
  (ADR-08, ADR-25). Before each start the Starter checks the installed PairSpot (`<queries>` for the package):
  exactly one signer, `hasMultipleSigners() == false`, SHA-256 of the certificate **equals the Starter's own**;
  `sourceDir` matches `^/data/app/(?!\.{1,2}/)[A-Za-z0-9._=+~-]+/(?!\.{1,2}/)[A-Za-z0-9._=+~-]+/base\.apk$`
  (no `.` or `..` as a folder); the Starter computes the
  SHA-256 `H` of that file itself. No signature permission, no `sharedUserId`.
- **The check lives in the Starter.** The daemon pins whatever APK it is loaded from (2.4), so it cannot detect
  a foreign APK itself; the Starter must not start one. Same rule as `start-daemon.ps1` (APK hash check).
- **Commands** (constants; the only variable parts are the validated path `P` and hash `H`, passed in single
  quotes):

| # | Command | Purpose |
|---|---|---|
| C1 | List shell processes named `pairspotd` | status before the start |
| C2 | In **one** shell invocation: `[ "$(sha256sum 'P' | cut -d' ' -f1)" = 'H' ] &&` stop running `pairspotd` of the shell user `&& setsid nohup app_process -Djava.class.path='P' /system/bin --nice-name=pairspotd …Main </dev/null >/dev/null 2>&1 &`, then wait (max. 5 s) until `pairspotd` exists | hash check and start without a gap (no TOCTOU), same start line as `start-daemon.ps1`; the wait is needed because without shell protocol v2 adbd kills the process group when the stream ends, possibly before `setsid` ran (S1 device test) |
| C3 | As C1, after 3 s | did the daemon come up |
| C4 | `settings put global adb_wifi_enabled 0` | only under the condition in 2.8.3 step 7 |

  Any shell output is only shown, never interpreted beyond "process present / absent".

#### 2.8.5 ADB key
- AndroidKeyStore RSA-2048, e = 65537 (the only format adb accepts), not exportable. S0 used the TEE (key
  generation 363 ms; StrongBox generation works too, 768 ms; S1 uses the TEE; StrongBox is deferred, section 9, item 5).
- User authentication required: timeout 15 s, `BIOMETRIC_STRONG | DEVICE_CREDENTIAL`;
  `setUnlockedDeviceRequired(true)`; `setInvalidatedByBiometricEnrollment(true)`. Without authentication the
  handshake fails inside the Keystore (`KEY_USER_NOT_AUTHENTICATED`, PoC-21).
- Purposes/paddings used in S0 (worked): SIGN + DECRYPT; digests NONE/SHA-256/384/512; signature paddings
  PKCS#1 + PSS; encryption paddings NONE + PKCS#1, randomized encryption not required. S1 keeps this set
  unchanged; trimming it needs one device test per purpose and is deferred (section 9, item 5).
- Client certificate: the self-signed certificate the Keystore creates for the key (no Bouncy Castle).
- "Delete pairing" in the Starter deletes the key and the GUID, and explains how to remove the entry from
  "Paired devices" in Android's settings.

#### 2.8.6 Lifetime and updates
- Android revokes an authorisation that was not used for 7 days (device: `authWindow = 604800000`, PoC-18
  log). If the phone runs longer than that without a start, the next start needs pairing again. The Starter
  detects the rejected key and leads to pairing.
- Every update = uninstall + reinstall of **both** apps (throwaway key) → Keystore key gone → pair again.
  The old entry under "Paired devices" stays and should be removed by hand (or by the Starter if
  **[PoC-23]** allows).
- Installing without a PC: download both APKs from the GitHub release and install them on the phone.
  Developer verification for such installs: out of scope for now (1.3, PoC-16).

#### 2.8.7 Permissions of the Starter (complete)
| Permission | Type | Purpose |
|---|---|---|
| `INTERNET` | normal | TCP connection to adbd on `127.0.0.1` only (hard-coded, no DNS) |
| `ACCESS_LOCAL_NETWORK` | runtime, exists from Android 17 | mDNS discovery on Android 17, if required (on Android 16 it is denied automatically and mDNS works without it, PoC-22; recheck on 17). From v0.4.2 requested at runtime before starting or pairing, only on Android 17+ |
| `USE_BIOMETRIC` | normal | Biometric prompt before each start |
| `POST_NOTIFICATIONS` | runtime | Only the pairing-code notification (ADR-31); asked for when the user starts pairing |
| `ACCESS_NETWORK_STATE` | normal | Whether a Wi-Fi network is connected: read when the Starter comes to the foreground, then a network callback only while it stays there (nothing in the background). Approved 2026-12-10 for the hint "No Wi-Fi connected" |

**Not** required: boot, foreground service, alarms, location, query of all packages (only `<queries>` for
PairSpot).

#### 2.8.8 Third-party code (ADR-30)
- **Own, small ADB client** written from the AOSP adb sources and protocol description (Apache 2.0,
  © The Android Open Source Project): connection, STLS, shell service, pairing. **No code from Shizuku**,
  no hidden APIs in the Starter.
- TLS 1.3 from the platform (`SSLContext`), `exportKeyingMaterial` via the public
  `android.net.ssl.SSLSockets` API (API 31+). **No Conscrypt library needed** (S0 finding).
- BoringSSL (Apache 2.0) built from the official source at a pinned commit with NDK + CMake, linked statically
  into a small JNI library for SPAKE2 only (Android offers no public SPAKE2). No prebuilt third-party packages.
- License texts and NOTICE files ship with the Starter (licenses page) and are listed in
  `THIRD_PARTY_NOTICES.md`. README thanks Shizuku (approach) and scrcpy (FakeContext approach) as inspiration.

#### 2.8.9 Logging and storage
No log. Private storage holds only: pinned GUID, why the last pairing ended (rejected or invalidated), time of
the last connection (for the 7-day hint), the last start (time, result code, short reason) and whether a start
ever succeeded (setup hints). Texts are formatted only when shown. logcat without keys, GUID, ports or
APK hashes.

#### 2.8.10 Main screen
Same structure and components as PairSpot: status card, a few hint lines at most, one filled main action plus
optionally one quieter one; below that the cards for warnings, hints, "Last start" and the pairing guide, each
only when needed; footer "Help / Licenses" with the version. "Delete pairing" is on
the help page. The status card is chosen by a pure function (`core/Status`, unit-tested), first match wins:

1. USB debugging off, PairSpot missing, PairSpot from another release or path (error colors)
2. Pairing being prepared, pairing in progress, waiting for Wireless Debugging, start running (with step)
3. Start failed in this session (error colors, reason as text)
4. Service running (also when not paired: it may have been started from the PC)
5. Checking the service (only while the state is unknown)
6. Pair again (key rejected or invalidated), not paired
7. Service not running, status unknown

Color semantics: error container only for problems that block. "Service not running" is neutral
(`surfaceContainerHigh`), because after every reboot it is the normal case; this differs on purpose from
PairSpot, where a missing service is an error. Running uses `secondaryContainer` like PairSpot's "Ready".
Hints only on deviation: "No Wi-Fi connected", last connection more than 7 days ago, and "Wireless Debugging
is on" whenever it is on while nothing needs it (service running or not running, start failed). Until the first successful start the card shows
"Setup, step n of 3". A key invalidated by a new screen lock or fingerprint is detected on opening with
`Signature.initSign` (no prompt, nothing signed). Hints share one card (`surfaceContainerLow`, one row each
with icon, dividers, an optional text button below the text so the text keeps the full width); without Wi-Fi, "still off" is not repeated. The
pairing guide is always the last card: open while not paired, folded otherwise. After pairing, Wireless Debugging
counts as "off" at the next start, whether it was on before or not (the Starter cannot tell why it is on),
so that start switches it off again; until then a hint offers to open the switch.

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
| T10 | Abuse of the exported provider | Malicious app | Binder delivery only from UID 2000; the status query only for the Starter package with the same signing key (`checkSignatures`), answer is one boolean; `query/insert/…` return nothing | very low |
| T3 | Replacement of the daemon code | Malicious app / attacker with file access | Load only from `/data/app/…` of the installed, signed APK; path check in the daemon | low |
| T4 | Injected app update with manipulated daemon | Whoever holds the signing key | **Throwaway key per build** – no key exists that could be stolen | very low |
| T5 | Uninstall + fake package with the same name | Attacker with ADB or user interaction | Start script starts the daemon only from the APK whose SHA-256 `install.cmd` recorded; certificate pinning to the APK the daemon was loaded from; daemon exits when the package disappears or changes | very low |
| T6 | Protocol abuse (fuzzing, flooding) | Malicious app (already fails at T1) | Fixed lengths, whitelisted commands, 1 command/transaction, switch commands serialised, 3 s rate limit | low |
| T7 | **Physical access + active USB debugging** | Person with the unlocked phone or an authorised PC | USB debugging must stay on (daemon dies with adbd, PoC-6); Wireless Debugging stays off (with the Starter: on only for the few seconds of a start, T13); authorise only your own PCs, revoke authorisations occasionally | **medium – largest residual risk, deliberately accepted** |
| T8 | Movement profile from logs | Apps with log access, ADB | No history, only "last event" in private storage, logcat without device data | low |
| T9 | Hotspot as an entry point into the phone | Devices within radio range | Android hotspot configuration (WPA2/WPA3, password) – outside PairSpot | same as without the app |

**Additional threats with the optional Starter (v0.4)** – only relevant if it is installed:

| # | Threat | Attacker | Countermeasure | Residual risk |
|---|---|---|---|---|
| T11 | Starter gets shell rights without the user | Bug or compromise of the Starter | Key usable only for 15 s after biometrics/PIN, only on an unlocked device; Wireless Debugging only by the user; no background components | low |
| T12 | Abuse of the shell window | Compromised Starter | Fixed command list C1–C4, no generic shell channel; window lasts seconds | **medium for a compromised Starter** (full shell during the window) – accepted, same as an authorised PC |
| T13 | Network exposure while Wireless Debugging is on | Devices in the same Wi-Fi | TLS port only with paired keys; window minimised (C4); start only in trusted networks; previously paired PCs connect automatically (observed 2026-12-08) → remove old pairings | low |
| T14 | Fake adbd (mDNS spoofing, local app listening on a port) | Device in the Wi-Fi, malicious app | Connect only to `127.0.0.1`; accept only the pinned GUID; TLS 1.3 client auth cannot be relayed usefully; success confirmed in PairSpot, not from shell output. adbd presents a new certificate per connection (S0), so the server cannot be pinned by certificate | low – worst case "false success" |
| T15 | Pairing code phishing / overlay | Malicious app | Code only asked in the pairing flow started by the user in the Starter, never during a start; the code is typed into the Starter's own notification (receiver not exported, explicit `PendingIntent`); explained in the help text | low |
| T16 | Starter starts a foreign "PairSpot" | Attacker who installs an app under the PairSpot name | Same-certificate check + strict path + hash check in the same shell invocation (2.8.4) | very low |
| T17 | Shell injection via the APK path | Manipulated `sourceDir` | Strict regex, single quotes, constant commands, no user input | very low |
| T18 | Leftover entries in "Paired devices" | – | Keys are worthless without the deleted private key; hint after updates; 7-day expiry | very low |
| T19 | CI signs a matching pair of malicious APKs | Compromised CI | As ADR-25 (pinned actions, attestation); unchanged in nature, now covers two APKs | low |
| T20 | Starter turns off a Wireless Debugging session the user needs | – | C4 only if Wireless Debugging was off when the operation started | very low |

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
- v0.4: the same throwaway key signs PairSpot **and** the Starter in the same run (local build and CI);
  that is what the Starter's trust binding relies on (2.8.4). Both are always updated as a pair.

### 3.5 In case of compromise
- Suspected abuse: reboot the phone (daemon gone), uninstall the app, revoke USB debugging authorisations
  in the developer options.
- Maximum damage from a takeover of the daemon protocol: turning the hotspot on/off (battery, data volume).
- Maximum damage from a takeover of the ADB authorisation: full shell – **independent of PairSpot**, but made
  permanently necessary by PairSpot → see T7.
- Starter (v0.4): uninstall the Starter, remove its entry under "Paired devices" (or "Revoke USB debugging
  authorisations"), switch Wireless Debugging off.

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
| 26 | Optional Starter as a **separate APK**; the PC script stays the normal way (v0.4) | PairSpot keeps no INTERNET permission and no ADB key; the Starter can be left out or uninstalled | Starter built into PairSpot; Starter as the default way |
| 27 | Wireless Debugging only switched on by the user; the Starter switches it off after the start if it was off before (v0.4) | no permanent network-exposed adbd, short window; PoC-18/19/20: daemon survives | Starter switches it on itself (impossible without a shell anyway); leaving it on |
| 28 | Pair once, key in the AndroidKeyStore, usable only 15 s after biometrics/PIN (v0.4) | no permanent self-service shell right; no routine of typing pairing codes (phishing training) | pairing with a throwaway key on every start (fallback if PoC-21 fails, new approval); permanent key without authentication (Shizuku style) |
| 29 | Trust binding via the same throwaway certificate + hash check in the start command (v0.4) | no TOFU, no confirmation dialog after updates; a matching foreign certificate is practically impossible | pinning on first use; relying on the daemon's own checks only |
| 30 | Own ADB client from the AOSP sources; platform TLS + public `SSLSockets.exportKeyingMaterial` (S0: no Conscrypt library needed) + BoringSSL from pinned source for SPAKE2; no Shizuku code (v0.4) | all Apache 2.0 and compatible with MIT; no dependence on a project with a history of distribution restrictions; no hidden APIs | copying Shizuku's ADB classes (Apache 2.0 since 2025, uses a hidden Conscrypt API); libadb-android (GPL-3.0/Apache dual, LGPL dependency, no audit); own SPAKE2 in Java |
| 31 | **Changed 2026-12-08 (owner decision after S0):** the Starter shows exactly one notification, the pairing-code entry, only while pairing; otherwise no notifications. PairSpot's notifications unchanged | split screen was cumbersome (and lost input when resizing); Android's pairing dialog stays open while the code is typed into the notification (PoC-25) | split screen; boot notification in the Starter; "Open Starter" button in PairSpot's boot notice |
| 32 | The Starter is mentioned only in PairSpot's in-app help page and the README, not in the setup (v0.4) | the PC way stays clearly the standard | Starter as a setup step |
| 33 | **Added 2026-12-15 (device finding):** recommend battery usage "Unrestricted"; setup step (skippable) and a warning on the main screen, no new permission | about 10 min after the last interaction Android moved PairSpot into the *frequent*/*rare* App Standby bucket (2 or 1 alarms per hour); the 10-minute battery check used up that quota, so the grace alarm after leaving the car came 10 min to about 1 h late. With the exemption the app is in the *exempted* bucket; it still does nothing without an event, so no extra drain | grace timer in the daemon (new daemon function), exact alarms (new permission) |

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
| 18 | With USB debugging on, switching Wireless Debugging on/off does not restart adbd | adbd PID + start time before/after | S0 ✅ | – |
| 19 | A daemon started over Wireless Debugging survives Wireless Debugging off and Wi-Fi loss | Start via `start-daemon` over the TLS transport, then switch off / drop Wi-Fi | S0 ✅ | – |
| 20 | The shell can switch Wireless Debugging off (`settings put global adb_wifi_enabled 0`) | Shell command, check setting + adbd PID | S0 ✅ | – |
| 21 | TLS 1.3 client authentication against adbd works with an auth-bound, non-exportable AndroidKeyStore RSA-2048 key (incl. required purposes/paddings, StrongBox vs. TEE speed); pairing with its public key | S0 test app | S0 ✅ (TEE; StrongBox handshake in S1) | Pairing with a throwaway key on every start (ADR-28 fallback) – new approval required |
| 22 | Loopback connection and mDNS discovery work with targetSdk 37 (`ACCESS_LOCAL_NETWORK`?) | S0 test app on Android 16 (17 when available) | S0 ✅ Android 16 / open for 17 | Port entry by hand as fallback |
| 23 | The shell may remove pairing entries (`MANAGE_DEBUGGING` / `IAdbManager.unpairDevice`) | Shell test | S0 partly | Hint to remove by hand |
| 24 | The Wireless Debugging settings page can be opened directly | S0 test app | S0 ❌ / fallback ✅ | Developer options scrolled to the entry |
| 25 | The pairing code can be entered while Android's pairing dialog stays open | S0 test app | S0 ✅ via notification | – |

### 6.1 M0 results (2026-12-03, test device, Android 16, security patch 2026-11-01)

| PoC | Result | Finding |
|---|---|---|
| 1 | ✅ | `TETHER_PRIVILEGED: granted=true` for the shell |
| 2 | ✅ | Hotspot on/off/status via `app_process` + FakeContext; hotspot stays on after the process exits |
| 3 | ✅ | Client has Internet, no provider block |
| 4 | ✅ | Survives unplugging the cable, screen off/standby and the vendor's battery saver (dies only when adbd restarts, see PoC-6) |
| 6 | ❌ | USB debugging off → adbd stops → daemon terminated (lives in adbd's cgroup). ~~Same when toggling Wireless Debugging~~ – corrected in v0.4: with USB debugging on, toggling Wireless Debugging does not stop the daemon (PoC-18/19, 6.2) |
| 9 | ✅ | `oom_score_adj -1000` (inherited from adbd) |
| 12 | ❌ | Turning the hotspot on disconnects Wi-Fi (no simultaneous operation) |
| 17 | ❌ socket / ✅ binder | Socket: `EACCES` due to SELinux. Binder: hand-over, re-hand-over after process start, ownership, rate limit all work |

### 6.2 Starter pre-tests (2026-12-08, test device, Android 16, security patch 2026-11-01, USB debugging on, no new code)

| PoC | Result | Finding |
|---|---|---|
| 18 | ✅ | `settings put global adb_wifi_enabled 1/0`: adbd PID and start time unchanged; adbd logs "adb wifi stopped" / "Waiting for persist.adb.tls_server.enable=1" (TLS server only). Matches AOSP (`AdbService`, `adb_wifi.cpp`) |
| 19 | ✅ | Daemon started by `start-daemon.ps1` over the TLS transport (`adb-<serial>-…._adb-tls-connect._tcp`): runs in adbd's cgroup, binder delivered; survives Wireless Debugging off and Wi-Fi off/on. Android switches Wireless Debugging off on network loss ("Network disconnected. Disabling adbwifi.") and does not switch it on again |
| 20 | ✅ | Shell can switch Wireless Debugging off; switching it on by shell (only used for the test) worked without a prompt on the trusted network, but not reliably: one of three attempts stayed off |
| 23 | partly | `MANAGE_DEBUGGING: granted=true` for the shell; `IAdbManager` is registered as service `adb`. `cmd adb` offers no unpair command, so only `service call adb <code> …` with version-dependent transaction codes would remain → not used in the MVP (hint to remove by hand), reconsider later |
| – | note | Authorisation window per key: 7 days (`authWindow = 604800000`). The already paired PC connected automatically via mDNS as soon as Wireless Debugging was on |

### 6.3 S0 results (2026-12-08, test device, Android 16, throwaway test app `poc-s0`, not in Git)

| PoC | Result | Finding |
|---|---|---|
| 21 | ✅ | Pairing via SPAKE2 (BoringSSL at a pinned commit, NDK r30, 240 KB library) in 857 ms incl. mDNS; device GUID = mDNS service name. After biometrics: TLS 1.3 (`TLS_AES_128_GCM_SHA256`) with the auth-bound TEE key in 65–72 ms, shell as `uid=2000(shell)`. Without authentication the Keystore refuses the signature (`KEY_USER_NOT_AUTHENTICATED`); with an unpaired key adbd answers `CERTIFICATE_UNKNOWN`. Platform TLS + `SSLSockets.exportKeyingMaterial` suffice. adbd presents a new certificate per connection |
| 22 | ✅ (16) | mDNS works without `ACCESS_LOCAL_NETWORK` on Android 16 (permission does not exist there, auto-denied). mdnsd kept a stale record of an earlier session (old port); the current service was named `<GUID> (2)` → try all candidates (done in the test app) |
| 23 | partly | see 6.2 |
| 24 | ❌ / ✅ | `SubSettings` + `WirelessDebuggingFragment`: `SecurityException`. Developer options with `:settings:fragment_args_key = toggle_adb_wireless` jump to the Wireless Debugging entry |
| 25 | ✅ | Split screen lost the typed code when the window was resized (activity recreated) and was cumbersome; the owner chose code entry via notification (ADR-31 changed): Android's pairing dialog stayed open, pairing ran in a non-exported receiver with `goAsync` |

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

### 7.3 Starter (v0.4)
Automated (JVM): path validation, command construction (C1–C4, quoting), certificate comparison, flow state
machine (Wireless Debugging off/on, auth cancelled, key rejected, PairSpot missing/foreign).

| # | Case | Acceptance criterion |
|---|---|---|
| SG1 | First pairing via the notification | Paired; key in the Keystore, GUID stored; notification gone afterwards |
| SG2 | After reboot: Wireless Debugging on, start, authentication | Daemon running, PairSpot shows "running"; Wireless Debugging off again |
| SG3 | Wireless Debugging already on before (e.g. other session) | Start works, Wireless Debugging stays on, hint shown |
| SG4 | Authentication cancelled / timed out | No connection, clear message |
| SG5 | No Wi-Fi | Clear message "Wi-Fi needed – or use the PC script" |
| SG6 | PairSpot missing or signed with another key | Start refused, nothing executed |
| SG7 | Pairing removed in Android / expired | Key rejected → leads to pairing again |
| SG8 | Update of both apps | Old pairing gone, pairing again works; hint about the old entry |
| SG9 | Daemon already running | Replaced like with `start-daemon` (one instance) |
| SG10 | PC script still works with the Starter installed | Unchanged behaviour |
| SG11 | Starter without USB debugging | Clear message, no start |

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

### S0 – Starter proof of concept (v0.4, only after approval of v0.4)
- Throwaway test app (not shipped): PoC 21–25.
- Build environment: NDK + CMake, BoringSSL from a pinned commit, locally and in GitHub Actions.
- → **Stop: device test by the project owner.** If PoC-21 fails: decide on the ADR-28 fallback.

### S1 – Starter MVP
- Module `:starter`: pairing, start flow, status, delete pairing, help, licenses, version; DE + EN.
- Unit tests (7.3); device checklist SG1–SG11.
- → **Stop: device test by the project owner.**
- **Done 2026-12-08:** SG1–SG11 passed on the test device (SG4/SG5 checked on screen by the owner). Fixes from
  the device test: C2 waits for the detached daemon (no shell protocol v2); ADB messages are matched to their
  stream (late CLSE of the previous command); developer options opened with `FLAG_ACTIVITY_CLEAR_TASK`.
  Observation SG11: with Wireless Debugging on, switching USB debugging off and on again does not stop adbd,
  so the daemon keeps running; the Starter still refuses to start without USB debugging (ADR-18 unchanged).

### S2 – Integration and release
- Build script and release workflow sign both APKs with the same throwaway key; release: Windows ZIP
  (main package, unchanged usage) + both APKs individually + SHA256SUMS + attestation.
- `install.cmd` optionally offers to install the Starter; `start-daemon.cmd` unchanged.
- PairSpot: Starter mentioned only on the help page (ADR-32); notifications unchanged.
- README (install without PC, update flow, 7-day expiry, acknowledgements), `THIRD_PARTY_NOTICES.md`, `SECURITY.md` scope.
- → **Stop: device test; commit and release only on the owner's instruction.**
- **Implemented 2026-12-08 (device test pending):** `build.ps1` builds and signs both APKs with one key and
  refuses differing versions or certificates; `install.ps1` asks whether to install or reinstall the Starter
  (`-Starter`/`-NoStarter`), checks both APKs against `SHA256SUMS` and warns if an old Starter stays behind;
  release ZIP and assets carry both APKs; CI and release check out the BoringSSL submodule and install NDK
  and CMake. App and Starter both 0.8.0. Before S2, the Starter's texts and layout were reworked with the
  owner (requirements card, "action needed" card for real errors, service status, 2.8.1).
  Fixes from the final review: success is shown only once PairSpot confirms the service (T14), and the
  Wireless Debugging note comes from Android's setting, not from the shell output; C4 is also sent after
  a failed start when the Starter switched Wireless Debugging on; one pairing at a time (a new key during
  a running pairing would leave adbd with the old one), pairing attempts kept within the (broadcast
  time limit); shell output capped at 64 KiB; one shared mDNS thread per process (Android delivers
  unregister callbacks after the discovery ended, so it is never shut down), late callbacks no longer
  registered; no work after the activity is destroyed; `install.ps1` starts the daemon before installing the Starter, and a Starter
  failure no longer stops it. Files derived from AOSP adb carry the Apache 2.0 change notice.
  Second review: a key invalidated by a new fingerprint or screen lock leads back to pairing (it was
  reported as "not reachable"); an expired unlock stops the port loop on every Keystore error form; mDNS
  failures count as "nothing found"; from Android 17 the Starter asks for `ACCESS_LOCAL_NETWORK` before
  starting or pairing (not yet tested on Android 17); "last result" is corrected when PairSpot does not
  confirm the start; "Open PairSpot" only appears with a success message; pairing tries every candidate
  within a 50 s deadline that a watchdog enforces; the pending action survives activity recreation
  during the permission dialog; `install.ps1` ignores a Starter APK of another version and `build.ps1` removes
  old APKs of the same version before signing.

## 9. Deliberately deferred decisions
1. How to proceed once the research budget is exhausted, if PoC 1–3 fail (semi-automatic app or stop).
2. ~~Final package name~~ – decided: `io.github.christian1297.pairspot`.
3. Developer verification for installing the APKs directly on the phone (without ADB) – ignored for now (v0.4).
4. Fallback if PoC-21 fails (pairing on every start) – decided after S0.
5. Starter key: trim purposes/paddings to what the platform TLS stack uses, and StrongBox instead of the TEE
   (handshake speed) – after S1, each with a device test.
6. Starter: pin adbd's TLS certificate on first use. Today, like the adb host, the Starter accepts any
   certificate; a local app posing as adbd under the paired name cannot use the key, but can make a start
   fail, keep Wireless Debugging on, or make the Starter discard its pairing (README, Security). Needs a
   device test that the certificate stays the same across Wireless Debugging sessions and reboots.
