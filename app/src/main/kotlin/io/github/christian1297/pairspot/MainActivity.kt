package io.github.christian1297.pairspot

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.christian1297.pairspot.daemon.Protocol
import io.github.christian1297.pairspot.data.AppSettings
import io.github.christian1297.pairspot.data.EventKind
import io.github.christian1297.pairspot.data.TriggerDevice
import io.github.christian1297.pairspot.engine.Event
import io.github.christian1297.pairspot.system.Bluetooth
import io.github.christian1297.pairspot.system.Environment
import io.github.christian1297.pairspot.system.Notifier
import io.github.christian1297.pairspot.ui.NotifyKind
import io.github.christian1297.pairspot.ui.PairSpotApp
import io.github.christian1297.pairspot.ui.PairSpotTheme
import io.github.christian1297.pairspot.ui.ServiceState
import io.github.christian1297.pairspot.ui.UiActions
import io.github.christian1297.pairspot.ui.UiModel
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity(), UiActions {
    private companion object {
        const val MIN_REFRESH_MS = 600L
        const val SETTINGS_DEBOUNCE_MS = 250L
        const val POLL_MS = 5_000L
        /** Short binder wait for UI status queries, so they never hold up engine events for long. */
        const val UI_BINDER_WAIT_MS = 1_000L
        /** Battery page of one app in the system settings (AOSP, not in the public SDK constants). */
        const val BATTERY_DETAIL_ACTION = "android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL"
    }

    private val model = UiModel()
    /** At most one status query in the controller queue (polling must not pile up). */
    private val statusPending = AtomicBoolean(false)
    private lateinit var settings: AppSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        settings = AppSettings(this)
        Notifier.ensureChannels(this)
        model.versionName = packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            .versionName.orEmpty()
        setContent { PairSpotTheme { PairSpotApp(model, this) } }
    }

    private val handler = Handler(Looper.getMainLooper())

    // Show Bluetooth changes immediately while the app is open (e.g. via quick settings).
    private val bluetoothState = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    // Show changes from the background (receivers, controller) immediately. Several writes
    // of one event are merged into a single refresh.
    private val settingsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        handler.removeCallbacks(storedStateRefresh)
        handler.postDelayed(storedStateRefresh, SETTINGS_DEBOUNCE_MS)
    }
    private val storedStateRefresh = Runnable {
        loadStoredState()
        queryStatus(feedback = false)
    }

    // The hotspot state also changes without PairSpot (quick settings): poll the service
    // regularly, but only while the app is visible. Off the main thread, nothing else.
    private val poll = object : Runnable {
        override fun run() {
            queryStatus(feedback = false)
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(bluetoothState, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), RECEIVER_NOT_EXPORTED)
        settings.observe(settingsChanged)
    }

    override fun onStop() {
        unregisterReceiver(bluetoothState)
        settings.stopObserving(settingsChanged)
        handler.removeCallbacks(storedStateRefresh)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        handler.postDelayed(poll, POLL_MS)
    }

    override fun onPause() {
        handler.removeCallbacks(poll)
        super.onPause()
    }

    override fun refresh() = refresh(feedback = false)

    override fun refreshWithFeedback() = refresh(feedback = true)

    /** Full refresh: system state (Bluetooth, permissions), stored state and service status. */
    private fun refresh(feedback: Boolean) {
        // Bluetooth off, but devices still stored as connected: catch up (hotspot off).
        val bluetoothOn = Environment.isBluetoothOn(this)
        if (settings.setupDone && settings.engineState.connected.isNotEmpty() && !bluetoothOn) {
            Controller.submit(this, Event.BluetoothOff)
        }
        // Adopt trigger devices that are already connected (e.g. right after setup or selection).
        if (settings.setupDone && bluetoothOn) Controller.syncConnected(this)
        loadSystemState()
        loadStoredState()
        queryStatus(feedback)
    }

    /** System state; only on resume, Bluetooth changes and user actions (involves system calls). */
    private fun loadSystemState() {
        model.bluetoothOn = Environment.isBluetoothFullyOn(this)
        model.btGranted = Bluetooth.hasPermission(this)
        // Re-read every time: right after Bluetooth is switched on the list would otherwise be empty.
        model.bondedDevices = if (model.btGranted && model.bluetoothOn) Bluetooth.bondedDevices(this) else emptyList()
        model.notificationsAllowed =
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
                getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        // The app is rarely opened; without an exemption Android revokes permissions after months.
        model.hibernationExempt = packageManager.isAutoRevokeWhitelisted
        // Without "Unrestricted" battery usage, App Standby delays the switch-off alarm.
        model.batteryExempt = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    }

    /** Settings and state from private storage (in memory, cheap). */
    private fun loadStoredState() {
        model.batteryThreshold = settings.batteryThreshold
        model.setupDone = settings.setupDone
        model.automation = settings.automationEnabled
        model.notifyOn = settings.notifyOn
        model.notifyOff = settings.notifyOff
        model.notifyHints = settings.notifyHints
        model.notifyErrors = settings.notifyErrors
        model.disconnectWifi = settings.disconnectWifi
        model.triggers = settings.triggers
        model.connected = settings.engineState.connected
        model.lastEvent = settings.lastEvent
    }

    private fun queryStatus(feedback: Boolean) {
        if (!statusPending.compareAndSet(false, true) && !feedback) return
        // No reset to CHECKING: the last known state stays until the response arrives.
        if (feedback) model.refreshing = true
        val started = SystemClock.elapsedRealtime()
        Controller.run({
            try {
                val r = DaemonClient.send(Protocol.CMD_STATUS, UI_BINDER_WAIT_MS)
                // The spinner should be visible briefly, even if the response comes immediately.
                val left = MIN_REFRESH_MS - (SystemClock.elapsedRealtime() - started)
                if (feedback && left > 0) SystemClock.sleep(left)
                r
            } finally {
                statusPending.set(false)
            }
        }) { r ->
            runOnUiThread {
                if (feedback) {
                    model.refreshing = false
                    model.refreshedCount++
                }
                val running = r != null && r.result != Protocol.RESULT_BAD_VERSION
                model.service = when {
                    r == null -> ServiceState.MISSING
                    !running -> ServiceState.OUTDATED
                    else -> ServiceState.RUNNING
                }
                model.hotspotOn = running && r.isOn
                model.hotspotOwned = running && r.owned
                // Background events may have arrived in the meantime.
                model.lastEvent = settings.lastEvent
                model.connected = settings.engineState.connected
            }
        }
    }

    // A changed setting switches on only if exactly this setting held the hotspot back; a hotspot
    // that was switched off by hand in the meantime stays off.
    override fun setBatteryThreshold(percent: Int) {
        settings.batteryThreshold = percent
        model.batteryThreshold = percent
        Controller.submit(this, Event.ThresholdChanged)
        if (settings.lastEvent?.kind == EventKind.SKIPPED_BATTERY) Controller.submit(this, Event.Reevaluate)
    }

    override fun setAutomation(enabled: Boolean) {
        settings.automationEnabled = enabled
        model.automation = enabled
        if (enabled) Controller.submit(this, Event.Reevaluate)
    }

    override fun setDisconnectWifi(enabled: Boolean) {
        settings.disconnectWifi = enabled
        model.disconnectWifi = enabled
        if (enabled && settings.lastEvent?.kind == EventKind.SKIPPED_WIFI) Controller.submit(this, Event.Reevaluate)
    }

    override fun setNotify(kind: NotifyKind, enabled: Boolean) {
        when (kind) {
            NotifyKind.ON -> settings.notifyOn = enabled
            NotifyKind.OFF -> settings.notifyOff = enabled
            NotifyKind.HINTS -> settings.notifyHints = enabled
            NotifyKind.ERRORS -> settings.notifyErrors = enabled
        }
        loadStoredState()
    }

    override fun saveTriggers(devices: List<TriggerDevice>) {
        settings.triggers = devices
        Controller.submit(this, Event.TriggersChanged(devices.map { it.address }.toSet()))
        refresh()
    }

    override fun finishSetup(devices: List<TriggerDevice>) {
        settings.triggers = devices
        settings.setupDone = true
        settings.lastBootCount = Environment.bootCount(this)
        refresh()
    }

    override fun test(command: Byte) {
        model.testResult = getString(R.string.test_waiting)
        Controller.run({ DaemonClient.send(command) }) { r ->
            val text = when {
                r == null -> getString(R.string.result_unreachable)
                r.result == Protocol.RESULT_OK -> getString(R.string.result_ok)
                r.result == Protocol.RESULT_NOT_OWNED -> getString(R.string.result_not_owned)
                r.result == Protocol.RESULT_RATE_LIMITED -> getString(R.string.result_rate_limited)
                r.result == Protocol.RESULT_TETHER_ERROR -> getString(R.string.result_tether_error, r.errorCode)
                r.result == Protocol.RESULT_BAD_VERSION -> getString(R.string.result_bad_version)
                else -> getString(R.string.result_unknown, r.result)
            }
            runOnUiThread {
                model.testResult = text
                refresh()
            }
        }
    }

    override fun openAppSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        )
    }

    override fun openHibernationSettings() {
        val intent = Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, Uri.fromParts("package", packageName, null))
        try {
            startActivity(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            openAppSettings()
        }
    }

    /**
     * Battery page of PairSpot, where "Unrestricted" is chosen. The direct page is not public API
     * on every device; the app info page (one tap away) is the fallback. No extra permission:
     * the user sets the exemption, the app only checks it.
     */
    override fun openBatterySettings() {
        val intent = Intent(BATTERY_DETAIL_ACTION, Uri.fromParts("package", packageName, null))
        try {
            startActivity(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            openAppSettings()
        }
    }
}
