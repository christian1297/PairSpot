package io.github.christian1297.pairspot.starter

import android.content.Context
import io.github.christian1297.pairspot.starter.adb.AdbKeys

/** Private storage of the Starter: the pinned GUID and the last result (SPEC 2.8.9). Nothing else. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("starter", Context.MODE_PRIVATE)

    var guid: String?
        get() = prefs.getString(KEY_GUID, null)
        set(value) = prefs.edit().apply {
            if (value == null) remove(KEY_GUID) else putString(KEY_GUID, value).putBoolean(KEY_EXPIRED, false)
        }.apply()

    /** adbd rejected the key (pairing removed in Android or expired after 7 days, SPEC 2.8.6). */
    var pairingExpired: Boolean
        get() = prefs.getBoolean(KEY_EXPIRED, false)
        set(value) = prefs.edit().putBoolean(KEY_EXPIRED, value).apply()

    /** Paired = key in the Keystore and the GUID adbd sent during pairing. */
    val isPaired: Boolean
        get() = guid != null && runCatching { AdbKeys.exists(AdbKeys.ADB_KEY) }.getOrDefault(false)

    var lastResult: String?
        get() = prefs.getString(KEY_LAST, null)
        set(value) = prefs.edit().putString(KEY_LAST, value).apply()

    fun forgetPairing() {
        runCatching { AdbKeys.delete(AdbKeys.ADB_KEY) }
        guid = null
        pairingExpired = false
    }

    companion object {
        private const val KEY_GUID = "guid"
        private const val KEY_LAST = "last_result"
        private const val KEY_EXPIRED = "pairing_expired"
    }
}
