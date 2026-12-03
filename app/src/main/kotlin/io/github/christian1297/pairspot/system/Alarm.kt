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
     * Re-arm the network watch after a false trigger (Wi-Fi still there). Re-registering at once
     * could loop while cellular is briefly a foreground network in parallel. Kept long so that
     * such a case cannot wake the phone often.
     */
    NETWORK_REARM(5 * 60_000L),

    /**
     * Switching on did not fit into the time budget of an event (it waited behind a long one):
     * evaluate again shortly. One-shot, only after such a rare case.
     */
    REEVALUATE(15_000L);

    fun schedule(context: Context) {
        val intent = pendingIntent(context) ?: return // only null with FLAG_NO_CREATE
        context.getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + delayMs,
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
