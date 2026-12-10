package io.github.christian1297.pairspot.starter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.util.Log
import io.github.christian1297.pairspot.starter.adb.AdbKeys
import io.github.christian1297.pairspot.starter.adb.AdbPairing
import io.github.christian1297.pairspot.starter.adb.Mdns
import io.github.christian1297.pairspot.starter.core.Rules
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pairing-code entry by notification with inline reply (SPEC 2.8.3, ADR-31): shown only while the
 * user pairs, so Android's pairing dialog can stay in the foreground; removed afterwards.
 */
object PairingNotification {
    private const val CHANNEL = "pairing"
    private const val ID = 1
    const val KEY_CODE = "code"

    fun show(context: Context, text: String, withInput: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_pairing), NotificationManager.IMPORTANCE_HIGH),
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notif_pairing_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(withInput)
            .setAutoCancel(!withInput)
        if (withInput) {
            // Mutable: Android fills in the typed text. Explicit, non-exported receiver.
            val reply = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, PairingReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            val input = RemoteInput.Builder(KEY_CODE).setLabel(context.getString(R.string.notif_pairing_input)).build()
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_notification),
                    context.getString(R.string.notif_pairing_action),
                    reply,
                ).addRemoteInput(input).build(),
            )
        }
        nm.notify(ID, builder.build())
    }

    fun isShowing(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == ID }

    fun cancel(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}

/** One pairing at a time: a new key while a pairing runs would leave adbd with the old one. */
object PairingState {
    val busy = AtomicBoolean(false)
}

/** Receives the code typed into the notification and pairs in the background (goAsync). */
class PairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val typed = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(PairingNotification.KEY_CODE)?.toString()
        // A second reply while pairing runs is dropped; the running one updates the notification.
        if (!PairingState.busy.compareAndSet(false, true)) return
        val pending = goAsync()
        Thread {
            try {
                pair(context, typed.orEmpty())
            } catch (e: Exception) {
                Log.w(TAG, "pairing failed: ${e.javaClass.simpleName}")
                PairingNotification.show(context, context.getString(R.string.notif_pairing_failed), withInput = true)
            } finally {
                PairingState.busy.set(false)
                pending.finish()
            }
        }.start()
    }

    private fun pair(context: Context, typed: String) {
        val deadline = SystemClock.elapsedRealtime() + PAIRING_DEADLINE_MS
        val code = Rules.normalizeCode(typed)
        if (code == null) {
            PairingNotification.show(context, context.getString(R.string.notif_pairing_bad_code), withInput = true)
            return
        }
        if (!AdbKeys.exists(AdbKeys.ADB_KEY)) {
            // Only pairing started in the Starter creates the key.
            PairingNotification.show(context, context.getString(R.string.notif_pairing_restart), withInput = false)
            return
        }
        PairingNotification.show(context, context.getString(R.string.notif_pairing_busy), withInput = false)
        val found = Mdns(context).discover("_adb-tls-pairing._tcp", 5, stopOnFirst = true) { Log.i(TAG, "mDNS: $it") }
        if (found.isEmpty()) {
            PairingNotification.show(context, context.getString(R.string.notif_pairing_no_dialog), withInput = true)
            return
        }
        val publicKey = AdbKeys.adbPublicKey(AdbKeys.ADB_KEY)
        var guid: String? = null
        // Every candidate (stale records are refused at once), all within one deadline that keeps the
        // whole pairing inside the broadcast time limit of goAsync (about 60 s); a watchdog enforces it.
        for (f in found) {
            if (SystemClock.elapsedRealtime() >= deadline) break
            guid = runCatching { AdbPairing.pair(f.port, code, publicKey, deadline) { Log.i(TAG, it) } }
                .onFailure { Log.w(TAG, "pairing attempt failed: ${it.javaClass.simpleName}") }
                .getOrNull()
            if (guid != null) break
        }
        if (guid == null || !Rules.isPlausibleGuid(guid)) {
            PairingNotification.show(context, context.getString(R.string.notif_pairing_failed), withInput = true)
            return
        }
        Store(context).guid = guid
        Log.i(TAG, "paired")
        PairingNotification.show(context, context.getString(R.string.notif_pairing_done), withInput = false)
    }

    companion object {
        private const val TAG = "PairSpotStarter"
        private const val PAIRING_DEADLINE_MS = 50_000L
    }
}
