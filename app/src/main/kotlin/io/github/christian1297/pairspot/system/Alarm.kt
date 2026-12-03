package io.github.christian1297.pairspot.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import io.github.christian1297.pairspot.receiver.AlarmReceiver

/**
 * Wake-up alarms, all inexact and without an extra permission. Android may defer them by up to
 * 75 % of the delay, and further in Doze (at most one alarm every ~9 minutes).
 */
enum class Alarm(val delayMs: Long) {
    /** Grace period after the last trigger device disconnects: 40 s means about 40 to 70 s. */
    GRACE(40_000L),

    /**
     * Battery check, only while an own hotspot is running and a threshold is set. Android no
     * longer delivers battery broadcasts to manifest receivers, so the app polls this rarely.
     */
    BATTERY(10 * 60_000L),

    /**
     * Re-arm the network watch when it fired while Wi-Fi still counted as connected. Not at once:
     * while cellular stays a foreground network, re-registering fires immediately and would loop.
     * The caller always passes the delay ([io.github.christian1297.pairspot.engine.NetworkRecheck]:
     * 15 s, 1 min, 5 min), so there is no default here.
     */
    NETWORK_REARM(0L),

    /**
     * Switching on did not fit into the time budget of an event (it waited behind a long one):
     * evaluate again shortly. One-shot, only after such a rare case.
     */
    REEVALUATE(15_000L);

    fun schedule(context: Context, afterMs: Long = delayMs) {
        val intent = pendingIntent(context) ?: return // only null with FLAG_NO_CREATE
        context.getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + afterMs,
            intent,
        )
    }

    fun cancel(context: Context) {
        // FLAG_NO_CREATE: only look up an existing PendingIntent; null means nothing is scheduled.
        val existing = pendingIntent(context, PendingIntent.FLAG_NO_CREATE) ?: return
        context.getSystemService(AlarmManager::class.java)?.cancel(existing)
        existing.cancel()
    }

    private fun pendingIntent(context: Context, extraFlags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, AlarmReceiver::class.java).setAction(name),
            PendingIntent.FLAG_IMMUTABLE or extraFlags,
        )
}
