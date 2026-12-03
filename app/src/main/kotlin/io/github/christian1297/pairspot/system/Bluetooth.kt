package io.github.christian1297.pairspot.system

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import io.github.christian1297.pairspot.R
import io.github.christian1297.pairspot.data.TriggerDevice
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Lists paired devices. No scan, no location (SPEC 2.7). */
object Bluetooth {

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun bondedDevices(context: Context): List<TriggerDevice> {
        if (!hasPermission(context)) return emptyList()
        return try {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
            // Never show the device address as the name, it would end up in messages (SPEC 3.3).
            val unnamed = context.getString(R.string.device_unnamed)
            adapter.bondedDevices.orEmpty()
                .map { TriggerDevice(it.address, it.alias ?: it.name ?: unnamed) }
                .sortedBy { it.name.lowercase() }
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    private val PROFILES = intArrayOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET, BluetoothProfile.LE_AUDIO)
    private const val PROXY_TIMEOUT_MS = 2_000L

    /**
     * Addresses of devices currently connected for audio or hands-free (public profile API).
     * Blocks for up to about 2 s, do not call on the UI thread. Empty if Bluetooth is off.
     */
    fun connectedAddresses(context: Context): Set<String> {
        if (!hasPermission(context)) return emptySet()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptySet()
        if (!Environment.isBluetoothOn(context)) return emptySet()
        val found = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val latch = CountDownLatch(PROFILES.size)
        for (profile in PROFILES) {
            val requested = try {
                adapter.getProfileProxy(
                    context,
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                            try {
                                proxy.connectedDevices.forEach { found += it.address }
                            } catch (e: SecurityException) {
                                // no permission: nothing found
                            } finally {
                                adapter.closeProfileProxy(p, proxy)
                                latch.countDown()
                            }
                        }

                        override fun onServiceDisconnected(p: Int) = Unit
                    },
                    profile,
                )
            } catch (e: RuntimeException) {
                false
            }
            if (!requested) latch.countDown()
        }
        latch.await(PROXY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return found.toSet()
    }
}
