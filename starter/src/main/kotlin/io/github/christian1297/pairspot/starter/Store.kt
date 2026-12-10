package io.github.christian1297.pairspot.starter

import android.content.Context
import android.content.SharedPreferences
import io.github.christian1297.pairspot.starter.adb.AdbKeys
import io.github.christian1297.pairspot.starter.core.Status

/**
 * Private storage of the Starter (SPEC 2.8.9): the pinned GUID, why a pairing ended, and when and
 * how the last start went. Nothing else.
 */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("starter", Context.MODE_PRIVATE)

    /** Set after a successful pairing; that also clears an old pairing issue and counts as a connection. */
    var guid: String?
        get() = prefs.getString(KEY_GUID, null)
        set(value) = prefs.edit().apply {
            if (value == null) {
                remove(KEY_GUID)
            } else {
                putString(KEY_GUID, value).remove(KEY_ISSUE).putLong(KEY_CONNECTED, System.currentTimeMillis())
            }
        }.apply()

    /** Why the last pairing ended (SPEC 2.8.6); null if it did not. */
    var pairingIssue: Status.PairingIssue?
        get() = prefs.getString(KEY_ISSUE, null)?.let { name -> Status.PairingIssue.entries.firstOrNull { it.name == name } }
        set(value) = prefs.edit().putString(KEY_ISSUE, value?.name).apply()

    /** Paired = key in the Keystore and the GUID adbd sent during pairing. */
    val isPaired: Boolean
        get() = guid != null && hasKey

    /** The ADB key exists in the Keystore (one Binder call; read it once and derive the rest). */
    val hasKey: Boolean
        get() = runCatching { AdbKeys.exists(AdbKeys.ADB_KEY) }.getOrDefault(false)

    /**
     * Pairing started here and not finished: a key exists but adbd has not sent a GUID yet. Derived from
     * storage, so it survives the Starter being closed while the user pairs in the settings.
     */
    val pairingOpen: Boolean
        get() = guid == null && hasKey

    // Held here: SharedPreferences keeps its listeners only weakly.
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    /** Calls [onChange] when the GUID changes, e.g. the receiver finishing a pairing while the Starter is open. */
    fun watchPairing(onChange: () -> Unit) {
        stopWatching()
        listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == KEY_GUID) onChange() }
            .also(prefs::registerOnSharedPreferenceChangeListener)
    }

    fun stopWatching() {
        listener?.let(prefs::unregisterOnSharedPreferenceChangeListener)
        listener = null
    }

    /** Last time adbd accepted the Starter (pairing or start): for the 7-day hint only. */
    val lastConnectedAt: Long?
        get() = prefs.getLong(KEY_CONNECTED, 0L).takeIf { it > 0 }

    /** The last start: when, and what came out of it. Formatted only when shown (language may change). */
    data class LastStart(val time: Long, val outcome: Outcome, val reason: String?)

    enum class Outcome { STARTED, RESTARTED, NOT_CONFIRMED, NO_SERVICE, HASH_MISMATCH, DAEMON_NOT_UP, FAILED }

    val lastStart: LastStart?
        get() {
            val time = prefs.getLong(KEY_START_TIME, 0L).takeIf { it > 0 } ?: return null
            val outcome = prefs.getString(KEY_START_OUTCOME, null)?.let { name -> Outcome.entries.firstOrNull { it.name == name } }
                ?: return null
            return LastStart(time, outcome, prefs.getString(KEY_START_REASON, null))
        }

    /** A start reached adbd; [connected] when adbd accepted the key. */
    fun recordStart(outcome: Outcome, reason: String? = null, connected: Boolean) {
        val now = System.currentTimeMillis()
        prefs.edit().apply {
            putLong(KEY_START_TIME, now).putString(KEY_START_OUTCOME, outcome.name).putString(KEY_START_REASON, reason)
            if (connected) putLong(KEY_CONNECTED, now)
        }.apply()
    }

    /** Correction once PairSpot did not confirm the service (T14). */
    fun markNotConfirmed() = prefs.edit().putString(KEY_START_OUTCOME, Outcome.NOT_CONFIRMED.name).apply()

    /** PairSpot confirmed the service: the setup is done. */
    fun markConfirmed() = prefs.edit().putBoolean(KEY_EVER_STARTED, true).apply()

    /**
     * Wireless Debugging counts as on only for pairing (set whenever pairing starts). The next start then
     * counts it as off and switches it off again afterwards (SPEC 2.8.3 step 7).
     */
    var wdOnForPairing: Boolean
        get() = prefs.getBoolean(KEY_WD_FOR_PAIRING, false)
        set(value) = prefs.edit().putBoolean(KEY_WD_FOR_PAIRING, value).apply()

    /** At least one start succeeded since installation: the setup hints are no longer shown. */
    val everStarted: Boolean
        get() = prefs.getBoolean(KEY_EVER_STARTED, false)

    fun forgetPairing(issue: Status.PairingIssue? = null) {
        runCatching { AdbKeys.delete(AdbKeys.ADB_KEY) }
        guid = null
        pairingIssue = issue
    }

    companion object {
        private const val KEY_GUID = "guid"
        private const val KEY_ISSUE = "pairing_issue"
        private const val KEY_CONNECTED = "last_connected"
        private const val KEY_START_TIME = "last_start_time"
        private const val KEY_START_OUTCOME = "last_start_outcome"
        private const val KEY_START_REASON = "last_start_reason"
        private const val KEY_EVER_STARTED = "ever_started"
        private const val KEY_WD_FOR_PAIRING = "wd_on_for_pairing"
    }
}
