package io.github.christian1297.pairspot.receiver

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.christian1297.pairspot.Controller
import io.github.christian1297.pairspot.data.AppSettings
import io.github.christian1297.pairspot.engine.Event
import io.github.christian1297.pairspot.system.Alarm
import io.github.christian1297.pairspot.system.Environment
import io.github.christian1297.pairspot.system.NetworkWatch

/** Hands the event to the controller and keeps the receiver open until it is done (goAsync). */
private fun BroadcastReceiver.dispatch(context: Context, event: Event, deviceName: String? = null) {
    val pending = goAsync()
    Controller.submit(context, event, deviceName) { pending.finish() }
}

/**
 * ACL connections and Bluetooth off. Exported because the system sends them; all actions are
 * protected system broadcasts and cannot be forged by apps.
 *
 * When Bluetooth is switched off, Android does not reliably report the ACL disconnect.
 * Adapter and profile broadcasts (A2DP, hands-free) therefore count too: if the adapter is
 * then off or turning off, all devices count as disconnected.
 */
class BtReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val settings = AppSettings(context)
        if (!settings.setupDone) return
        val action = intent.action ?: return
        if (action != BluetoothDevice.ACTION_ACL_CONNECTED && action != BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            // Adapter or profile change: only relevant if Bluetooth is off and devices still count as connected.
            if (settings.engineState.connected.isNotEmpty() && !Environment.isBluetoothOn(context)) {
                Log.i("PairSpot", "Bluetooth off detected")
                dispatch(context, Event.BluetoothOff)
            }
            return
        }
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        val address = device.address ?: return
        // Drop foreign devices early: no thread, no daemon contact.
        if (address !in settings.triggerAddresses && address !in settings.engineState.connected) return
        val name = settings.nameOf(address)
        if (action == BluetoothDevice.ACTION_ACL_CONNECTED) {
            dispatch(context, Event.DeviceConnected(address), name)
        } else {
            dispatch(context, Event.DeviceDisconnected(address), name)
        }
    }
}

/** Cellular became the foreground network (Wi-Fi gone), see [NetworkWatch]. Not exported. */
class NetworkReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val settings = AppSettings(context)
        if (!settings.setupDone || settings.engineState.connected.isEmpty()) return
        dispatch(context, Event.NetworkChanged)
    }
}

/** All [Alarm]s, told apart by the intent action. Not exported. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val settings = AppSettings(context)
        if (!settings.setupDone) return
        when (intent.action) {
            Alarm.GRACE.name -> dispatch(context, Event.GraceExpired)
            Alarm.BATTERY.name -> dispatch(context, Event.BatteryCheck)
            Alarm.REEVALUATE.name -> dispatch(context, Event.Reevaluate)
            Alarm.NETWORK_REARM.name -> if (settings.engineState.connected.isNotEmpty()) NetworkWatch.arm(context)
        }
    }
}

/**
 * Reboot: reset state, "start service" hint.
 *
 * Android 15+ also sends BOOT_COMPLETED when a force-stopped app starts again. Only a changed
 * system boot counter counts as a real reboot; otherwise it was a force stop, after which
 * alarms and connection state are lost.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val settings = AppSettings(context)
        if (!settings.setupDone) return
        val bootCount = Environment.bootCount(context)
        val realBoot = bootCount == -1 || bootCount != settings.lastBootCount
        settings.lastBootCount = bootCount
        dispatch(context, if (realBoot) Event.Boot else Event.StateLost)
    }
}
