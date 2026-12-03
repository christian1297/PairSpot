package io.github.christian1297.pairspot.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import io.github.christian1297.pairspot.engine.EngineState
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

data class TriggerDevice(val address: String, val name: String)

/** Kind of the last event; the text is localized only in the UI. */
enum class EventKind {
    HOTSPOT_ON,
    HOTSPOT_ALREADY_ON,
    HOTSPOT_OFF,
    HOTSPOT_OFF_BLUETOOTH,
    HOTSPOT_OFF_BATTERY,
    OFF_NOT_OWNED,
    SKIPPED_AUTOMATION_OFF,
    SKIPPED_AIRPLANE,
    SKIPPED_WIFI,
    SKIPPED_MOBILE_DATA,
    SKIPPED_BATTERY,
    ERROR_DAEMON_MISSING,
    ERROR_DAEMON_OUTDATED,
    ERROR_TETHER,
    ERROR_OFF,
}

/** Only one entry, overwritten. The device is stored by name only, never by address. */
data class LastEvent(val timeMillis: Long, val deviceName: String?, val kind: EventKind, val code: Int)

/**
 * Settings and state in private app storage (see [write] for how changes are saved).
 */
class AppSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pairspot", Context.MODE_PRIVATE)

    /** For the UI: reports every change (also from receivers in the same process). */
    fun observe(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)

    fun stopObserving(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    var setupDone by flag("setup_done", false)
    var automationEnabled by flag("automation_enabled", true)
    var notifyOn by flag("notify_on", true)
    var notifyOff by flag("notify_off", true)
    var notifyHints by flag("notify_hints", true)
    var notifyErrors by flag("notify_errors", true)

    /** Switch on even on Wi-Fi (Android then disconnects Wi-Fi). */
    var disconnectWifi by flag("disconnect_wifi", false)

    /** Battery threshold in percent; 0 = off. No effect while charging. */
    var batteryThreshold: Int
        get() = prefs.getInt(KEY_BATTERY_THRESHOLD, 0).coerceIn(0, BATTERY_MAX)
        set(value) = write { putInt(KEY_BATTERY_THRESHOLD, value) }

    /** Re-arms of the network watch since the last fresh arm (caps false-trigger wake-ups). */
    var networkRearms: Int
        get() = prefs.getInt(KEY_NETWORK_REARMS, 0)
        set(value) = write { putInt(KEY_NETWORK_REARMS, value) }

    /** Last seen boot counter. Distinguishes a real reboot from the end of a force stop. */
    var lastBootCount: Int
        get() = prefs.getInt(KEY_BOOT_COUNT, -1)
        set(value) = write { putInt(KEY_BOOT_COUNT, value) }

    var triggers: List<TriggerDevice>
        get() = prefs.getStringSet(KEY_TRIGGERS, emptySet()).orEmpty()
            .mapNotNull { entry ->
                val parts = entry.split(SEPARATOR, limit = 2)
                if (parts.size == 2) TriggerDevice(parts[0], parts[1]) else null
            }
            .sortedBy { it.name.lowercase() }
        set(value) {
            val encoded = value.map { it.address + SEPARATOR + it.name.replace(SEPARATOR, " ") }.toSet()
            write { putStringSet(KEY_TRIGGERS, encoded) }
        }

    val triggerAddresses: Set<String> get() = triggers.map { it.address }.toSet()

    fun nameOf(address: String): String? = triggers.firstOrNull { it.address == address }?.name

    var engineState: EngineState
        get() = EngineState(prefs.getStringSet(KEY_CONNECTED, emptySet()).orEmpty().toSet())
        set(value) = write { putStringSet(KEY_CONNECTED, value.connected) }

    /** Name of the last disconnected trigger device, for the event after the grace period. */
    var lastDisconnectedName: String?
        get() = prefs.getString(KEY_LAST_DISCONNECTED, null)
        set(value) = write { putString(KEY_LAST_DISCONNECTED, value) }

    var lastEvent: LastEvent?
        get() {
            val kind = prefs.getString(KEY_LAST_KIND, null)?.let { name ->
                EventKind.entries.firstOrNull { it.name == name }
            } ?: return null
            return LastEvent(
                timeMillis = prefs.getLong(KEY_LAST_TIME, 0),
                deviceName = prefs.getString(KEY_LAST_NAME, null),
                kind = kind,
                code = prefs.getInt(KEY_LAST_CODE, 0),
            )
        }
        set(value) = write {
            if (value == null) {
                remove(KEY_LAST_KIND)
            } else {
                putLong(KEY_LAST_TIME, value.timeMillis)
                putString(KEY_LAST_NAME, value.deviceName)
                putString(KEY_LAST_KIND, value.kind.name)
                putInt(KEY_LAST_CODE, value.code)
            }
        }

    private fun flag(key: String, default: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = prefs.getBoolean(key, default)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) = write { putBoolean(key, value) }
    }

    /**
     * Background writes (receivers, controller) are synchronous: the process may be frozen or
     * killed right after an event, and an asynchronous write could then be lost. Writes from the
     * UI thread happen while the app is in the foreground and use apply(), so no disk I/O blocks
     * the UI. Both update the in-memory values immediately.
     */
    @SuppressLint("ApplySharedPref", "UseKtx")
    private fun write(block: SharedPreferences.Editor.() -> Unit) {
        val editor = prefs.edit().apply(block)
        if (Looper.myLooper() == Looper.getMainLooper()) editor.apply() else editor.commit()
    }

    companion object {
        /** Highest selectable battery threshold in percent. */
        const val BATTERY_MAX = 40

        private const val SEPARATOR = "\t"
        private const val KEY_BATTERY_THRESHOLD = "battery_threshold"
        private const val KEY_BOOT_COUNT = "boot_count"
        private const val KEY_NETWORK_REARMS = "network_rearms"
        private const val KEY_TRIGGERS = "triggers"
        private const val KEY_CONNECTED = "connected"
        private const val KEY_LAST_DISCONNECTED = "last_disconnected_name"
        private const val KEY_LAST_TIME = "last_time"
        private const val KEY_LAST_NAME = "last_name"
        private const val KEY_LAST_KIND = "last_kind"
        private const val KEY_LAST_CODE = "last_code"
    }
}
