package io.github.christian1297.pairspot.system

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import io.github.christian1297.pairspot.receiver.NetworkReceiver

/**
 * Reports the loss of Wi-Fi without a running process.
 *
 * A network callback via PendingIntent fires only once; ConnectivityService removes it 5 s after
 * delivery. It is therefore only armed when needed (a trigger device is connected and Wi-Fi
 * blocked switching on) and waits for cellular to become the foreground network, i.e. for Wi-Fi
 * to go away.
 */
object NetworkWatch {
    private const val TAG = "PairSpot"

    fun arm(context: Context) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_FOREGROUND)
            .build()
        val intent = watchIntent(context) ?: return // only null with FLAG_NO_CREATE
        try {
            cm.registerNetworkCallback(request, intent)
            Log.i(TAG, "Network watch armed")
        } catch (e: RuntimeException) {
            Log.w(TAG, "Network watch not registered: ${e.javaClass.simpleName}")
        }
    }

    fun disarm(context: Context) {
        Alarm.NETWORK_REARM.cancel(context)
        // FLAG_NO_CREATE: null means the watch was never armed.
        val existing = watchIntent(context, PendingIntent.FLAG_NO_CREATE) ?: return
        try {
            context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(existing)
        } catch (e: RuntimeException) {
            // Already removed by the system after it fired, nothing to do.
        }
    }

    private fun watchIntent(context: Context, extraFlags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, NetworkReceiver::class.java),
            // Mutable so the system can attach network extras; the intent is explicit.
            PendingIntent.FLAG_MUTABLE or extraFlags,
        )
}
