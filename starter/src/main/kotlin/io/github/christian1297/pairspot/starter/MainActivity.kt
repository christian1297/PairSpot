package io.github.christian1297.pairspot.starter

import android.Manifest
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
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
import io.github.christian1297.pairspot.starter.ui.StarterApp
import io.github.christian1297.pairspot.starter.ui.StarterTheme
import io.github.christian1297.pairspot.starter.ui.UiState
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

/**
 * The only exported component (SPEC 2.8.1). Everything runs while it is in the foreground:
 * no service, no boot receiver, no alarms.
 */
class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: Store

    private var ui by mutableStateOf(UiState())

    /** Wireless Debugging was off when the user tapped "Start" (SPEC 2.8.3 step 2 and 7). */
    private var wasOffAtStart = false
    private var pairingStarted = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) beginPairing() else ui = ui.copy(message = getString(R.string.msg_notifications_denied), started = false)
        }

    /** What waits for the local network permission (Android 17, SPEC 2.8.7); kept across recreation. */
    private enum class Pending { START, PAIR }
    private var pendingLocalNetwork: Pending? = null

    private val localNetworkPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val pending = pendingLocalNetwork
            pendingLocalNetwork = null
            when {
                !granted -> ui = ui.copy(message = getString(R.string.msg_local_network_denied), started = false)
                pending == Pending.START -> checkAndStart()
                pending == Pending.PAIR -> askNotificationsAndPair()
            }
        }

    /** mDNS needs the local network permission from Android 17; on Android 16 it does not exist. */
    private fun withLocalNetwork(pending: Pending) {
        if (Build.VERSION.SDK_INT < 37 || checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED) {
            if (pending == Pending.START) checkAndStart() else askNotificationsAndPair()
        } else {
            pendingLocalNetwork = pending
            localNetworkPermission.launch(LOCAL_NETWORK)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingLocalNetwork?.let { outState.putString(KEY_PENDING, it.name) }
    }

    private val wdObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            refresh()
            if (ui.phase == UiState.Phase.WAITING_FOR_WD && DeviceChecks.wirelessDebugging(this@MainActivity)) {
                prepareStart()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = Store(this)
        pendingLocalNetwork = savedInstanceState?.getString(KEY_PENDING)?.let { name -> Pending.entries.firstOrNull { it.name == name } }
        ui = ui.copy(version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty())
        setContent {
            StarterTheme {
                StarterApp(
                    state = ui,
                    onStart = ::onStartTapped,
                    onCancelWait = { ui = ui.copy(phase = UiState.Phase.IDLE, message = null) },
                    onOpenWirelessDebugging = { openWd() },
                    onPair = ::onPairTapped,
                    onOpenPairSpot = { if (!DeviceChecks.openPairSpot(this)) refresh() },
                    onForgetPairing = ::forgetPairing,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        contentResolver.registerContentObserver(DeviceChecks.wirelessDebuggingUri, false, wdObserver)
        refresh()
        if (ui.phase == UiState.Phase.IDLE) checkDaemon()
        // The pairing notification disappears when the user returns after pairing (SPEC 2.8.3).
        if (store.isPaired || !pairingStarted) PairingNotification.cancel(this)
        if (store.isPaired) pairingStarted = false
        // Back from the settings with Wireless Debugging switched on: continue the start.
        if (ui.phase == UiState.Phase.WAITING_FOR_WD && ui.wirelessDebugging) prepareStart()
    }

    override fun onPause() {
        super.onPause()
        contentResolver.unregisterContentObserver(wdObserver)
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    private fun refresh() {
        val pairSpot = DeviceChecks.pairSpot(this)
        ui = ui.copy(
            usbDebugging = DeviceChecks.usbDebugging(this),
            wirelessDebugging = DeviceChecks.wirelessDebugging(this),
            paired = store.isPaired,
            pairingExpired = store.pairingExpired,
            pairSpot = pairSpot.state,
            lastResult = store.lastResult,
        )
    }

    private fun blocker(): Rules.Blocker? {
        refresh()
        return Rules.firstBlocker(ui.usbDebugging, ui.paired, ui.pairSpot, ui.wirelessDebugging)
    }

    private fun onStartTapped() {
        if (ui.phase != UiState.Phase.IDLE) return
        withLocalNetwork(Pending.START)
    }

    private fun checkAndStart() {
        wasOffAtStart = !DeviceChecks.wirelessDebugging(this)
        when (blocker()) {
            null -> prepareStart()
            Rules.Blocker.WIRELESS_DEBUGGING_OFF -> {
                // Waits in the foreground; the observer continues once the user switched it on.
                ui = ui.copy(phase = UiState.Phase.WAITING_FOR_WD, message = null)
                openWd()
            }
            else -> ui = ui.copy(message = getString(R.string.msg_check_status), started = false)
        }
    }

    private fun openWd() {
        if (!DeviceChecks.openWirelessDebugging(this)) ui = ui.copy(message = getString(R.string.msg_no_settings), started = false)
    }

    /** Checks, PairSpot hash and mDNS run before the prompt, so the 15 s key window is for the connection only. */
    private fun prepareStart() {
        if (blocker() != null) {
            ui = ui.copy(phase = UiState.Phase.IDLE, message = getString(R.string.msg_check_status), started = false)
            return
        }
        val apk = DeviceChecks.pairSpot(this).apkPath ?: return
        val guid = store.guid ?: return
        ui = ui.copy(phase = UiState.Phase.SEARCHING, message = null)
        onWorker {
            val hash = runCatching { DeviceChecks.sha256(apk) }.getOrNull()
            // A refused mDNS discovery (e.g. missing local network permission) means: nothing found.
            val ports = runCatching { StartRunner.discoverPorts(this, guid) }.getOrDefault(emptyList())
            main.post {
                if (isDestroyed) return@post
                when {
                    hash == null -> finish(StartRunner.Result.Failed("hash"))
                    ports.isEmpty() -> finish(StartRunner.Result.NoService)
                    else -> authenticate(ports, apk, hash)
                }
            }
        }
    }

    private fun authenticate(ports: List<Int>, apk: String, hash: String) {
        if (isFinishing || isDestroyed) return
        ui = ui.copy(phase = UiState.Phase.AUTHENTICATING)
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
                    ui = ui.copy(phase = UiState.Phase.STARTING)
                    val wasOff = wasOffAtStart
                    onWorker {
                        val r = StartRunner.run(ports, apk, hash, wasOff)
                        main.post { finish(r) }
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) =
                    finish(StartRunner.Result.NotAuthenticated)
            },
        )
    }

    private fun finish(result: StartRunner.Result) {
        val outcome = when (result) {
            is StartRunner.Result.Started ->
                getString(if (result.replaced) R.string.result_replaced else R.string.result_started)
            StartRunner.Result.NoService -> getString(R.string.result_no_service)
            StartRunner.Result.KeyRejected, StartRunner.Result.KeyInvalidated -> {
                // Authorisation removed or expired: lead back to pairing (SPEC 2.8.6).
                store.forgetPairing()
                store.pairingExpired = true
                getString(R.string.result_key_rejected)
            }
            StartRunner.Result.NotAuthenticated -> getString(R.string.result_not_authenticated)
            StartRunner.Result.HashMismatch -> getString(R.string.result_hash_mismatch)
            StartRunner.Result.DaemonNotUp -> getString(R.string.result_daemon_not_up)
            is StartRunner.Result.Failed -> getString(R.string.result_failed, result.reason)
        }
        // Wireless Debugging as Android reports it now, not as the shell output claims (T13, T14).
        // Only when the Starter changed it: that it stays on is already said below the start button.
        val wdNote = when {
            !wasOffAtStart -> null
            DeviceChecks.wirelessDebugging(this) -> R.string.result_wd_still_on
            result is StartRunner.Result.Started -> R.string.result_wd_off
            else -> null
        }
        // Each sentence on its own line.
        val text = if (wdNote == null) outcome else outcome + "\n" + getString(wdNote)
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
        store.lastResult = "$time · $text"
        if (isDestroyed) return
        // A rejected key is shown by the "action needed" card, not twice.
        val shown = if (result == StartRunner.Result.KeyRejected || result == StartRunner.Result.KeyInvalidated) null else text
        val started = result is StartRunner.Result.Started
        ui = ui.copy(phase = UiState.Phase.IDLE, message = shown, started = started)
        refresh()
        // Success counts only once PairSpot confirms the service (T14), not because of the shell output.
        checkDaemon { running ->
            if (started && running == false) {
                val notConfirmed = getString(R.string.result_not_confirmed)
                store.lastResult = "$time · $notConfirmed"
                ui = ui.copy(message = notConfirmed, started = false, lastResult = store.lastResult)
            }
        }
    }

    /** Asks PairSpot in the background whether its service is running (SPEC 2.8.1). */
    private fun checkDaemon(then: (Boolean?) -> Unit = {}) {
        if (ui.pairSpot != Rules.PairSpotState.OK) {
            ui = ui.copy(daemonRunning = null)
            return
        }
        onWorker {
            val running = DeviceChecks.daemonRunning(this)
            main.post {
                if (isDestroyed) return@post
                ui = ui.copy(daemonRunning = running)
                then(running)
            }
        }
    }

    /** After onDestroy the worker is shut down; late results of a running start are dropped. */
    private fun onWorker(task: () -> Unit) {
        if (!worker.isShutdown) worker.execute(task)
    }

    private fun onPairTapped() = withLocalNetwork(Pending.PAIR)

    private fun askNotificationsAndPair() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            beginPairing()
        }
    }

    /** A fresh ADB key for every pairing (SPEC 2.8.5); then notification + developer options. */
    private fun beginPairing() {
        // A new key while the receiver still pairs would leave adbd with the old one.
        if (PairingState.busy.get()) {
            ui = ui.copy(message = getString(R.string.msg_pairing_running), started = false)
            return
        }
        ui = ui.copy(phase = UiState.Phase.PREPARING_PAIRING, message = null)
        onWorker {
            val ok = runCatching {
                store.guid = null
                AdbKeys.generate(AdbKeys.ADB_KEY, authBound = true, strongBox = false)
            }.onFailure { Log.w("PairSpotStarter", "key generation failed: ${it.javaClass.simpleName}") }.isSuccess
            main.post {
                if (isDestroyed) return@post
                ui = ui.copy(phase = UiState.Phase.IDLE)
                if (!ok) {
                    ui = ui.copy(message = getString(R.string.msg_key_failed), started = false)
                    return@post
                }
                pairingStarted = true
                PairingNotification.show(this, getString(R.string.notif_pairing_text), withInput = true)
                openWd()
                refresh()
            }
        }
    }

    private fun forgetPairing() {
        store.forgetPairing()
        PairingNotification.cancel(this)
        ui = ui.copy(message = getString(R.string.msg_pairing_deleted), started = false)
        refresh()
    }

    private companion object {
        // Runtime permission from Android 17 (API 37); the string avoids depending on the SDK constant.
        const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
        const val KEY_PENDING = "pending_local_network"
    }
}
