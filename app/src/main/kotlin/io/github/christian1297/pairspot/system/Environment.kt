package io.github.christian1297.pairspot.system

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.BatteryManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import android.telephony.TelephonyManager
import io.github.christian1297.pairspot.data.AppSettings
import io.github.christian1297.pairspot.engine.Conditions

/** Reads the conditions for the engine, using only ACCESS_NETWORK_STATE, no location. */
object Environment {

    fun conditions(context: Context, settings: AppSettings): Conditions = Conditions(
        automationEnabled = settings.automationEnabled,
        airplaneMode = isAirplaneMode(context),
        mobileDataEnabled = isMobileDataEnabled(context),
        wifiConnected = isWifiConnected(context),
        disconnectWifi = settings.disconnectWifi,
        batteryBlocked = isBatteryBlocked(context, settings.batteryThreshold),
    )

    /** Battery below the threshold and not charging (SPEC F12). No permission needed via BatteryManager. */
    fun isBatteryBlocked(context: Context, threshold: Int): Boolean {
        if (threshold <= 0) return false
        val bm = context.getSystemService(BatteryManager::class.java) ?: return false
        if (bm.isCharging) return false
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return level in 0 until threshold
    }

    /** true only when Bluetooth is fully on (for display, e.g. the device list). */
    fun isBluetoothFullyOn(context: Context): Boolean = try {
        context.getSystemService(BluetoothManager::class.java)?.adapter?.state == BluetoothAdapter.STATE_ON
    } catch (e: SecurityException) {
        false
    }

    /** false only when Bluetooth is definitely off or turning off. */
    fun isBluetoothOn(context: Context): Boolean = try {
        val state = context.getSystemService(BluetoothManager::class.java)?.adapter?.state
        state == null || state == BluetoothAdapter.STATE_ON || state == BluetoothAdapter.STATE_TURNING_ON
    } catch (e: SecurityException) {
        true
    }

    /** System boot counter (Settings.Global.BOOT_COUNT), -1 if not readable. */
    fun bootCount(context: Context): Int =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    private fun isAirplaneMode(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0

    /** Any Wi-Fi as the active network blocks switching on (SPEC F6). */
    fun isWifiConnected(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /** null if it cannot be queried (PoC-13); then nothing is blocked. */
    private fun isMobileDataEnabled(context: Context): Boolean? = try {
        context.getSystemService(TelephonyManager::class.java)?.isDataEnabled
    } catch (e: SecurityException) {
        null
    }
}
