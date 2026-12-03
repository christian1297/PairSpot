package io.github.christian1297.pairspot.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.christian1297.pairspot.MainActivity
import io.github.christian1297.pairspot.R
import io.github.christian1297.pairspot.data.AppSettings

/**
 * Notifications (SPEC F8). Four kinds, each with its own channel (adjustable in the system
 * settings) and its own switch in the app:
 * - switched on, switched off: short, disappear after one minute
 * - hints ("hotspot stays off" because of mobile data or battery)
 * - errors (service missing or outdated, Android refused to switch)
 */
object Notifier {
    private const val CHANNEL_PROBLEMS = "problems"
    private const val CHANNEL_HINTS = "hints"
    private const val CHANNEL_ON = "on"
    private const val CHANNEL_OFF = "off"

    private const val ID_PROBLEM = 10
    private const val ID_HINT = 11
    private const val ID_ON = 12
    private const val ID_DAEMON = 13
    private const val ID_OFF = 14

    /** On/off messages stay visible for one minute (request from device test M1). */
    private const val SHORT_MESSAGE_TIMEOUT_MS = 60_000L

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(
                    CHANNEL_PROBLEMS,
                    context.getString(R.string.channel_problems),
                    NotificationManager.IMPORTANCE_HIGH,
                ),
                NotificationChannel(
                    CHANNEL_HINTS,
                    context.getString(R.string.channel_hints),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
                NotificationChannel(
                    CHANNEL_ON,
                    context.getString(R.string.channel_on),
                    NotificationManager.IMPORTANCE_LOW,
                ),
                NotificationChannel(
                    CHANNEL_OFF,
                    context.getString(R.string.channel_off),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            ),
        )
    }

    fun problem(context: Context, text: String) {
        if (!AppSettings(context).notifyErrors) return
        cancel(context, ID_ON)
        post(context, ID_PROBLEM, CHANNEL_PROBLEMS, context.getString(R.string.notif_problem_title), text)
    }

    fun hint(context: Context, title: String, text: String) {
        if (!AppSettings(context).notifyHints) return
        post(context, ID_HINT, CHANNEL_HINTS, title, text)
    }

    /** Service missing or outdated. Own ID so that it disappears once the service is back. */
    fun daemonProblem(context: Context, text: String) {
        if (!AppSettings(context).notifyErrors) return
        cancel(context, ID_ON)
        post(context, ID_DAEMON, CHANNEL_PROBLEMS, context.getString(R.string.notif_daemon_title), text)
    }

    /**
     * Reminder after a reboot, under the service ID so it disappears once the service is back.
     * A hint like "hotspot stays off": the hotspot cannot switch until the service is started.
     */
    fun daemonHint(context: Context, title: String, text: String) {
        if (!AppSettings(context).notifyHints) return
        post(context, ID_DAEMON, CHANNEL_HINTS, title, text)
    }

    /** The service reported back: messages about a missing or outdated service are obsolete. */
    fun clearDaemonProblem(context: Context) = cancel(context, ID_DAEMON)

    fun switchedOn(context: Context, text: String) {
        cancel(context, ID_OFF)
        if (!AppSettings(context).notifyOn) return
        post(context, ID_ON, CHANNEL_ON, text, null, timeoutMs = SHORT_MESSAGE_TIMEOUT_MS)
    }

    fun switchedOff(context: Context, text: String) {
        cancel(context, ID_ON)
        if (!AppSettings(context).notifyOff) return
        post(context, ID_OFF, CHANNEL_OFF, text, null, timeoutMs = SHORT_MESSAGE_TIMEOUT_MS)
    }

    /** After switching on successfully, old problem and hint messages are obsolete. */
    fun clearProblems(context: Context) {
        cancel(context, ID_PROBLEM)
        cancel(context, ID_HINT)
        cancel(context, ID_DAEMON)
    }

    private fun cancel(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java)?.cancel(id)
    }

    private fun post(
        context: Context,
        id: Int,
        channel: String,
        title: String,
        text: String?,
        timeoutMs: Long = 0,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        ensureChannels(context)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
        if (text != null) {
            builder.setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
        }
        // The lock screen shows only the app name: no device name, no details.
        builder.setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(
                Notification.Builder(context, channel)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(context.getString(R.string.app_name))
                    .build(),
            )
        if (timeoutMs > 0) builder.setTimeoutAfter(timeoutMs)
        try {
            nm.notify(id, builder.build())
        } catch (e: SecurityException) {
            // Notification permission revoked in the meantime; the event is still shown in the app.
        }
    }
}
