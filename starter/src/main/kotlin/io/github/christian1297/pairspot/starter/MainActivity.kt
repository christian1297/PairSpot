package io.github.christian1297.pairspot.starter

import android.Manifest
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.christian1297.pairspot.starter.adb.AdbKeys
import io.github.christian1297.pairspot.starter.core.Rules
import io.github.christian1297.pairspot.starter.core.Status
import io.github.christian1297.pairspot.starter.core.Status.Work
import io.github.christian1297.pairspot.starter.ui.Failure
import io.github.christian1297.pairspot.starter.ui.StarterActions
import io.github.christian1297.pairspot.starter.ui.StarterApp
import io.github.christian1297.pairspot.starter.ui.StarterTheme
import io.github.christian1297.pairspot.starter.ui.UiState
import io.github.christian1297.pairspot.starter.ui.UiState.Note
import java.util.concurrent.Executors

/**
 * The only exported component (SPEC 2.8.1). Everything runs while it is in the foreground:
 * no service, no boot receiver, no alarms.
 */
class MainActivity : ComponentActivity(), StarterActions {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: Store

    private var ui by mutableStateOf(UiState())

    /** Wireless Debugging was off when the user tapped "Start" (SPEC 2.8.3 step 2 and 7). */
    private var wasOffAtStart = false

    /** The Starter was really left (settings opened), not just covered by a permission dialog. */
    private var wentAway = false

    /** APK path of PairSpot from the last refresh. */
    private var pairSpotApk: String? = null

    /** Counts starts: a result of a start that was cancelled in the meantime is dropped. */
    private var run = 0

    /** The unlock prompt was cancelled by the user (not a lockout or another error). */
    private var unlockCanceled = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) beginPairing() else ui = ui.copy(note = Note.NOTIFICATIONS_DENIED)
        }

    /** What waits for the local network permission (Android 17, SPEC 2.8.7); kept across recreation. */
    private enum class Pending { START, PAIR }
    private var pendingLocalNetwork: Pending? = null

    private val localNetworkPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val pending = pendingLocalNetwork
            pendingLocalNetwork = null
            when {
                !granted -> ui = ui.copy(note = Note.LOCAL_NETWORK_DENIED)
                pending == Pending.START -> checkAndStart()
                pending == Pending.PAIR -> askNotificationsAndPair()
            }
        }

    /** mDNS needs the local network permission from Android 17; on Android 16 it does not exist. */
    private fun withLocalNetwork(pending: Pending) {
        if (hasLocalNetwork()) {
            if (pending == Pending.START) checkAndStart() else askNotificationsAndPair()
        } else {
            pendingLocalNetwork = pending
            localNetworkPermission.launch(LOCAL_NETWORK)
        }
    }

    private fun hasLocalNetwork() =
        Build.VERSION.SDK_INT < 37 || checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    private val wdObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            refresh()
            if (ui.work == Work.WAITING_FOR_WD && ui.wirelessDebugging) prepareStart()
        }
    }

    /** Wi-Fi networks, tracked only while the Starter is in the foreground (no battery cost). */
    private val wifiNetworks = mutableSetOf<Network>()
    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            main.post {
                wifiNetworks += network
                ui = ui.copy(wifiConnected = true)
            }
        }

        override fun onLost(network: Network) {
            main.post {
                wifiNetworks -= network
                ui = ui.copy(wifiConnected = wifiNetworks.isNotEmpty())
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = Store(this)
        savedInstanceState?.let { restore(it) }
        val version = packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).versionName
        ui = ui.copy(version = version.orEmpty())
        setContent {
            StarterTheme { StarterApp(state = ui, actions = this) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingLocalNetwork?.let { outState.putString(KEY_PENDING, it.name) }
        // Only waiting for Wireless Debugging can go on after recreation; a running start is lost with the old worker.
        outState.putBoolean(KEY_WAITING, ui.work == Work.WAITING_FOR_WD)
        outState.putBoolean(KEY_WAS_OFF, wasOffAtStart)
        outState.putBoolean(KEY_WENT_AWAY, wentAway)
        outState.putString(KEY_FAILURE, ui.failure?.kind?.name)
        outState.putString(KEY_FAILURE_REASON, ui.failure?.reason)
        outState.putString(KEY_NOTE, ui.note?.name)
    }

    private fun restore(state: Bundle) {
        pendingLocalNetwork = state.getString(KEY_PENDING)?.let { name -> Pending.entries.firstOrNull { it.name == name } }
        wasOffAtStart = state.getBoolean(KEY_WAS_OFF)
        wentAway = state.getBoolean(KEY_WENT_AWAY)
        ui = ui.copy(
            work = if (state.getBoolean(KEY_WAITING)) Work.WAITING_FOR_WD else Work.IDLE,
            failure = state.getString(KEY_FAILURE)
                ?.let { name -> Failure.Kind.entries.firstOrNull { it.name == name } }
                ?.let { Failure(it, state.getString(KEY_FAILURE_REASON)) },
            note = state.getString(KEY_NOTE)?.let { name -> Note.entries.firstOrNull { it.name == name } },
        )
    }

    override fun onResume() {
        super.onResume()
        contentResolver.registerContentObserver(DeviceChecks.wirelessDebuggingUri, false, wdObserver)
        // The receiver stores the GUID while the Starter is open: show "paired" at once.
        store.watchPairing { refresh() }
        watchWifi()
        refresh()
        // The pairing notification disappears once pairing is done or was given up (SPEC 2.8.3). An open
        // pairing gets it back if it is gone, e.g. after a reboot, so the code can still be entered.
        if (!ui.pairingInProgress) {
            PairingNotification.cancel(this)
        } else if (!PairingState.busy.get() && !PairingNotification.isShowing(this) && hasNotificationPermission()) {
            PairingNotification.show(this, getString(R.string.notif_pairing_text), withInput = true)
        }
        val cameBack = wentAway
        wentAway = false
        when {
            // Back from the settings with Wireless Debugging switched on: continue the start.
            ui.work == Work.WAITING_FOR_WD && ui.wirelessDebugging -> prepareStart()
            // Back without it (no Wi-Fi, or changed one's mind): no endless waiting. Not after a mere
            // permission dialog, which pauses the Starter without leaving it.
            ui.work == Work.WAITING_FOR_WD && cameBack -> ui = ui.copy(work = Work.IDLE, note = Note.WD_STILL_OFF)
            ui.work == Work.IDLE -> {
                checkDaemon { running -> if (running == true && ui.work == Work.IDLE) ui = ui.copy(failure = null) }
                checkKey()
            }
            else -> Unit
        }
    }

    override fun onPause() {
        super.onPause()
        contentResolver.unregisterContentObserver(wdObserver)
        store.stopWatching()
        runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(wifiCallback) }
    }

    override fun onStop() {
        super.onStop()
        wentAway = true
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    /** First value at once (no flicker), then changes from the callback, e.g. Wi-Fi switched in quick settings. */
    private fun watchWifi() {
        wifiNetworks.clear()
        ui = ui.copy(wifiConnected = DeviceChecks.wifiConnected(this))
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            // Wireless debugging also works on a Wi-Fi without internet.
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { getSystemService(ConnectivityManager::class.java)?.registerNetworkCallback(request, wifiCallback) }
    }

    private fun refresh() {
        val hasGuid = store.guid != null
        val hasKey = store.hasKey
        val paired = hasGuid && hasKey
        val pairSpot = DeviceChecks.pairSpot(this)
        pairSpotApk = pairSpot.apkPath
        val wd = DeviceChecks.wirelessDebugging(this)
        // Off again after pairing (by the start or by hand): nothing left over from pairing. Not while
        // pairing is being prepared or open: then it is still off because the user has yet to switch it on.
        if (!wd && paired && store.wdOnForPairing) store.wdOnForPairing = false
        ui = ui.copy(
            usbDebugging = DeviceChecks.usbDebugging(this),
            wirelessDebugging = wd,
            paired = paired,
            pairingIssue = store.pairingIssue,
            pairingInProgress = !hasGuid && hasKey,
            pairSpot = pairSpot.state,
            lastStart = store.lastStart,
            everStarted = store.everStarted,
            wdLeftOnFromPairing = wd && paired && store.wdOnForPairing,
            pairingMayHaveExpired = Status.pairingMayHaveExpired(paired, store.lastConnectedAt, System.currentTimeMillis()),
            note = ui.note?.takeIf { stillTrue(it, wd) },
        )
    }

    /** A note disappears as soon as what it says is no longer true. */
    private fun stillTrue(note: Note, wdOn: Boolean): Boolean = when (note) {
        Note.NOTIFICATIONS_DENIED -> !hasNotificationPermission()
        Note.LOCAL_NETWORK_DENIED -> !hasLocalNetwork()
        Note.WD_NOT_SWITCHED_OFF -> wdOn
        Note.WD_STILL_OFF -> !wdOn
        Note.PAIRING_RUNNING -> PairingState.busy.get()
        else -> true
    }

    /** A key invalidated by a new screen lock or fingerprint is noticed at once, without a prompt (SPEC 2.8.6). */
    private fun checkKey() {
        if (!ui.paired) return
        onWorker {
            if (!AdbKeys.isInvalidated(AdbKeys.ADB_KEY)) return@onWorker
            main.post {
                if (isDestroyed || ui.work != Work.IDLE) return@post
                store.forgetPairing(Status.PairingIssue.INVALIDATED)
                refresh()
            }
        }
    }

    /** Uses the state of the last refresh; callers refresh first. */
    private fun blocker(): Rules.Blocker? =
        Rules.firstBlocker(ui.usbDebugging, ui.paired, ui.pairSpot, ui.wirelessDebugging)

    // --- actions of the UI ---

    override fun start() {
        if (ui.work != Work.IDLE) return
        withLocalNetwork(Pending.START)
    }

    override fun cancel() {
        run++
        val wdLeftOn = wasOffAtStart && DeviceChecks.wirelessDebugging(this)
        ui = ui.copy(work = Work.IDLE, note = if (wdLeftOn) Note.WD_NOT_SWITCHED_OFF else null)
    }

    override fun openWirelessDebugging() {
        if (!DeviceChecks.openDeveloperOptions(this)) ui = ui.copy(work = Work.IDLE, note = Note.NO_SETTINGS)
    }

    override fun openDeveloperOptions() {
        if (!DeviceChecks.openDeveloperOptions(this, DeviceChecks.KEY_USB_DEBUGGING)) ui = ui.copy(note = Note.NO_SETTINGS)
    }

    override fun openWifiSettings() {
        DeviceChecks.openWifiSettings(this)
    }

    override fun openNoteSettings(note: Note) {
        when (note) {
            Note.NOTIFICATIONS_DENIED -> DeviceChecks.openNotificationSettings(this)
            Note.LOCAL_NETWORK_DENIED -> DeviceChecks.openAppSettings(this)
            else -> Unit
        }
    }

    override fun openPairSpot() {
        if (!DeviceChecks.openPairSpot(this)) refresh()
    }

    override fun pair() = withLocalNetwork(Pending.PAIR)

    /** Gives up the pairing started here: the unused key goes, an earlier pairing issue stays. */
    override fun cancelPairing() {
        if (PairingState.busy.get()) {
            ui = ui.copy(note = Note.PAIRING_RUNNING)
            return
        }
        PairingNotification.cancel(this)
        store.forgetPairing(store.pairingIssue)
        refresh()
    }

    override fun forgetPairing() {
        store.forgetPairing()
        PairingNotification.cancel(this)
        ui = ui.copy(failure = null, note = Note.PAIRING_DELETED)
        refresh()
    }

    // --- start (SPEC 2.8.3) ---

    private fun checkAndStart() {
        ui = ui.copy(failure = null, note = null)
        // Switched on only for pairing counts as off: the user did not choose to keep it on.
        wasOffAtStart = !DeviceChecks.wirelessDebugging(this) || store.wdOnForPairing
        refresh()
        when (blocker()) {
            null -> prepareStart()
            Rules.Blocker.WIRELESS_DEBUGGING_OFF -> {
                // Waits in the foreground; the observer or the return from the settings continues.
                ui = ui.copy(work = Work.WAITING_FOR_WD)
                wentAway = false
                openWirelessDebugging()
            }
            else -> Unit // The status card shows what is missing.
        }
    }

    /** Checks, PairSpot hash and mDNS run before the prompt, so the 15 s key window is for the connection only. */
    private fun prepareStart() {
        val apk = pairSpotApk
        val guid = store.guid
        if (blocker() != null || apk == null || guid == null) {
            ui = ui.copy(work = Work.IDLE)
            return
        }
        val thisRun = ++run
        ui = ui.copy(work = Work.SEARCHING, note = null)
        onWorker {
            val hash = runCatching { DeviceChecks.sha256(apk) }.getOrNull()
            // A refused mDNS discovery (e.g. missing local network permission) means: nothing found.
            val ports = runCatching { StartRunner.discoverPorts(this, guid) }.getOrDefault(emptyList())
            main.post {
                if (isDestroyed || thisRun != run) return@post
                when {
                    hash == null -> onStartResult(StartRunner.Result.Failed("hash"))
                    ports.isEmpty() -> onStartResult(StartRunner.Result.NoService)
                    else -> authenticate(ports, apk, hash)
                }
            }
        }
    }

    private fun authenticate(ports: List<Int>, apk: String, hash: String) {
        if (isFinishing || isDestroyed) return
        ui = ui.copy(work = Work.AUTHENTICATING)
        unlockCanceled = false
        val prompt = BiometricPrompt.Builder(this)
            .setTitle(getString(R.string.auth_title))
            .setSubtitle(getString(R.string.auth_subtitle))
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(
            CancellationSignal(),
            mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    // From here on no cancel: C4 must still switch Wireless Debugging off (SPEC 2.8.3).
                    ui = ui.copy(work = Work.STARTING)
                    val wasOff = wasOffAtStart
                    onWorker {
                        val r = StartRunner.run(ports, apk, hash, wasOff)
                        main.post { onStartResult(r) }
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    unlockCanceled = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                    onStartResult(StartRunner.Result.NotAuthenticated, fromPrompt = true)
                }
            },
        )
    }

    /** [fromPrompt]: the unlock prompt failed; otherwise the 15 s window ran out during the connection. */
    private fun onStartResult(result: StartRunner.Result, fromPrompt: Boolean = false) {
        when (result) {
            is StartRunner.Result.Started -> store.recordStart(
                if (result.replaced) Store.Outcome.RESTARTED else Store.Outcome.STARTED, connected = true,
            )
            StartRunner.Result.NoService -> store.recordStart(Store.Outcome.NO_SERVICE, connected = false)
            StartRunner.Result.HashMismatch -> store.recordStart(Store.Outcome.HASH_MISMATCH, connected = true)
            StartRunner.Result.DaemonNotUp -> store.recordStart(Store.Outcome.DAEMON_NOT_UP, connected = true)
            is StartRunner.Result.Failed -> store.recordStart(Store.Outcome.FAILED, result.reason, connected = false)
            // Authorisation removed or invalidated: lead back to pairing (SPEC 2.8.6).
            StartRunner.Result.KeyRejected -> store.forgetPairing(Status.PairingIssue.REJECTED)
            StartRunner.Result.KeyInvalidated -> store.forgetPairing(Status.PairingIssue.INVALIDATED)
            StartRunner.Result.NotAuthenticated -> Unit
        }
        if (isDestroyed) return
        // Wireless Debugging as Android reports it now, not as the shell output claims (T13, T14).
        // Mentioned only when it differs from what the user expects: off again after a start.
        val wdLeftOn = wasOffAtStart && DeviceChecks.wirelessDebugging(this)
        val note = when {
            // Wireless Debugging still on is said by the general hint below the status card.
            result == StartRunner.Result.NotAuthenticated && fromPrompt && unlockCanceled -> Note.UNLOCK_CANCELED
            wdLeftOn -> Note.WD_NOT_SWITCHED_OFF
            result == StartRunner.Result.NotAuthenticated -> if (fromPrompt) Note.UNLOCK_FAILED else Note.UNLOCK_EXPIRED
            else -> null
        }
        val failure = failureOf(result)
        refresh()
        if (result !is StartRunner.Result.Started) {
            ui = ui.copy(work = Work.IDLE, failure = failure, note = note)
            checkDaemon()
            return
        }
        // Success counts only once PairSpot confirms the service (T14), not because of the shell output.
        ui = ui.copy(work = Work.CONFIRMING, note = null)
        checkDaemon { running ->
            if (running == false) {
                store.markNotConfirmed()
                refresh()
                ui = ui.copy(work = Work.IDLE, failure = Failure(Failure.Kind.NOT_CONFIRMED), note = note)
            } else {
                store.markConfirmed()
                refresh()
                ui = ui.copy(work = Work.IDLE, note = note)
            }
        }
    }

    private fun failureOf(result: StartRunner.Result): Failure? = when (result) {
        StartRunner.Result.NoService -> Failure(Failure.Kind.NO_SERVICE)
        StartRunner.Result.HashMismatch -> Failure(Failure.Kind.HASH_MISMATCH)
        StartRunner.Result.DaemonNotUp -> Failure(Failure.Kind.DAEMON_NOT_UP)
        is StartRunner.Result.Failed -> Failure(Failure.Kind.OTHER, result.reason)
        else -> null
    }

    /** Asks PairSpot in the background whether its service is running (SPEC 2.8.1). */
    private fun checkDaemon(then: (Boolean?) -> Unit = {}) {
        if (ui.pairSpot != Rules.PairSpotState.OK) {
            ui = ui.copy(daemonRunning = null, checking = false)
            then(null)
            return
        }
        // Only an unknown state shows "Checking": a known one stays until the answer, so nothing flickers.
        if (ui.daemonRunning == null) ui = ui.copy(checking = true)
        onWorker {
            val running = DeviceChecks.daemonRunning(this)
            main.post {
                if (isDestroyed) return@post
                ui = ui.copy(daemonRunning = running, checking = false)
                then(running)
            }
        }
    }

    /** After onDestroy the worker is shut down; late results of a running start are dropped. */
    private fun onWorker(task: () -> Unit) {
        if (!worker.isShutdown) worker.execute(task)
    }

    // --- pairing (SPEC 2.8.5) ---

    private fun hasNotificationPermission() =
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun askNotificationsAndPair() {
        if (!hasNotificationPermission()) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            beginPairing()
        }
    }

    /** A fresh ADB key for every pairing (SPEC 2.8.5); then notification + developer options. */
    private fun beginPairing() {
        // A new key while the receiver still pairs would leave adbd with the old one.
        if (PairingState.busy.get()) {
            ui = ui.copy(note = Note.PAIRING_RUNNING)
            return
        }
        // Pairing needs Wireless Debugging, and the Starter cannot tell why it is on: after pairing it is
        // always treated as on only for pairing (hint, and the next start switches it off).
        store.wdOnForPairing = true
        ui = ui.copy(work = Work.PREPARING_PAIRING, note = null, failure = null)
        onWorker {
            val ok = runCatching {
                store.guid = null
                AdbKeys.generate(AdbKeys.ADB_KEY, authBound = true, strongBox = false)
            }.onFailure { Log.w("PairSpotStarter", "key generation failed: ${it.javaClass.simpleName}") }.isSuccess
            main.post {
                if (isDestroyed) return@post
                ui = ui.copy(work = Work.IDLE)
                refresh()
                if (!ok) {
                    ui = ui.copy(note = Note.KEY_FAILED)
                    return@post
                }
                PairingNotification.show(this, getString(R.string.notif_pairing_text), withInput = true)
                openWirelessDebugging()
            }
        }
    }

    private companion object {
        // Runtime permission from Android 17 (API 37); the string avoids depending on the SDK constant.
        const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
        const val KEY_PENDING = "pending_local_network"
        const val KEY_WAITING = "waiting_for_wd"
        const val KEY_WAS_OFF = "wd_was_off"
        const val KEY_WENT_AWAY = "went_away"
        const val KEY_FAILURE = "failure"
        const val KEY_FAILURE_REASON = "failure_reason"
        const val KEY_NOTE = "note"
    }
}
