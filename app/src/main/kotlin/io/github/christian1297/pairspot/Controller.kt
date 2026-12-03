package io.github.christian1297.pairspot

import android.content.Context
import android.os.SystemClock
import android.util.Log
import io.github.christian1297.pairspot.daemon.Protocol
import io.github.christian1297.pairspot.data.AppSettings
import io.github.christian1297.pairspot.data.EventKind
import io.github.christian1297.pairspot.data.LastEvent
import io.github.christian1297.pairspot.engine.Action
import io.github.christian1297.pairspot.engine.Engine
import io.github.christian1297.pairspot.engine.Event
import io.github.christian1297.pairspot.engine.NetworkRecheck
import io.github.christian1297.pairspot.engine.SkipReason
import io.github.christian1297.pairspot.system.Alarm
import io.github.christian1297.pairspot.system.Bluetooth
import io.github.christian1297.pairspot.system.Environment
import io.github.christian1297.pairspot.system.NetworkWatch
import io.github.christian1297.pairspot.system.Notifier
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Runs events through the engine and carries out the actions.
 * A single background thread: events are processed strictly one after another.
 */
object Controller {
    private const val TAG = "PairSpot"
    private const val RETRY_DELAY_MS = 10_000L
    private const val OFF_RATE_LIMIT_WAIT_MS = 3_500L

    /**
     * Time budget of an event, counted from its arrival (not from its start on the executor):
     * a receiver's goAsync() window ends after about 60 s, after which Android may kill the
     * process. Work that no longer fits is deferred via an alarm instead of being cut off.
     */
    private const val EVENT_BUDGET_MS = 55_000L

    /** Worst cases (daemon timeouts plus the binder wait of [DaemonClient]). */
    private const val STATUS_WORST_MS = 6_000L
    private const val ON_WORST_MS = 35_000L
    private const val OFF_WORST_MS = 20_000L

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pairspot-controller")
    }

    /** Processes the event in the background, then calls [done] (e.g. PendingResult.finish). */
    fun submit(context: Context, event: Event, deviceName: String? = null, done: () -> Unit = {}) {
        val app = context.applicationContext
        val deadline = SystemClock.elapsedRealtime() + EVENT_BUDGET_MS
        executor.execute {
            try {
                process(app, event, deviceName, deadline)
            } catch (e: RuntimeException) {
                Log.e(TAG, "Event failed: ${e.javaClass.simpleName}")
            } finally {
                done()
            }
        }
    }

    /**
     * Catches up on connections PairSpot missed (device was already connected when it was
     * selected or when the app was reinstalled). Only adds, never removes.
     */
    fun syncConnected(context: Context) {
        val app = context.applicationContext
        executor.execute {
            try {
                val settings = AppSettings(app)
                if (!settings.setupDone) return@execute
                val missing = Bluetooth.connectedAddresses(app)
                    .filter { it in settings.triggerAddresses && it !in settings.engineState.connected }
                for (address in missing) {
                    Log.i(TAG, "Adopted already connected trigger device")
                    val deadline = SystemClock.elapsedRealtime() + EVENT_BUDGET_MS
                    process(app, Event.DeviceConnected(address), settings.nameOf(address), deadline)
                }
            } catch (e: RuntimeException) {
                Log.e(TAG, "Sync failed: ${e.javaClass.simpleName}")
            }
        }
    }

    /** For the UI: same queue, so nothing runs in parallel to the daemon calls of events. */
    fun <T> run(block: () -> T, result: (T) -> Unit) {
        executor.execute {
            try {
                result(block())
            } catch (e: RuntimeException) {
                Log.e(TAG, "Task failed: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun process(context: Context, incoming: Event, deviceName: String?, deadline: Long) {
        val settings = AppSettings(context)
        // Bluetooth off, but devices still count as connected: Android did not report the
        // disconnect. Any event catches up on that - except a new connection and the start-over
        // events (right after boot Bluetooth is not on yet, and the state is reset anyway).
        val catchesUp = incoming !is Event.DeviceConnected && incoming != Event.Boot && incoming != Event.StateLost
        val event = if (catchesUp && settings.engineState.connected.isNotEmpty() && !Environment.isBluetoothOn(context)) {
            Event.BluetoothOff
        } else {
            incoming
        }
        if (event == Event.BluetoothOff) settings.lastDisconnectedName = connectedName(settings)
        val conditions = Environment.conditions(context, settings)
        val decision = Engine.decide(settings.engineState, event, settings.triggerAddresses, conditions)
        settings.engineState = decision.state
        if (event is Event.DeviceDisconnected && deviceName != null && decision.state.connected.isEmpty()) {
            settings.lastDisconnectedName = deviceName
        }
        Log.i(TAG, "${event.javaClass.simpleName} -> ${decision.actions.joinToString { it.javaClass.simpleName }}")

        // Without a connected trigger device no watch is needed.
        if (decision.state.connected.isEmpty()) {
            NetworkWatch.disarm(context)
            Alarm.BATTERY.cancel(context)
            Alarm.REEVALUATE.cancel(context)
        }

        val name = deviceName ?: connectedName(settings)
        for (action in decision.actions) {
            when (action) {
                Action.CancelGrace -> Alarm.GRACE.cancel(context)
                Action.ScheduleGrace -> Alarm.GRACE.schedule(context)
                // Behind a long-running event the remaining budget may be too short: defer. A
                // re-evaluation switches on, the grace alarm switches off (if still disconnected).
                Action.SwitchOn -> if (fits(deadline, STATUS_WORST_MS + ON_WORST_MS)) {
                    switchOn(context, settings, name, deadline)
                } else {
                    defer(context, Alarm.REEVALUATE)
                }
                Action.SwitchOff -> if (fits(deadline, STATUS_WORST_MS + OFF_WORST_MS)) {
                    switchOff(
                        context,
                        settings,
                        settings.lastDisconnectedName,
                        if (event == Event.BluetoothOff) EventKind.HOTSPOT_OFF_BLUETOOTH else EventKind.HOTSPOT_OFF,
                        deadline,
                    )
                } else {
                    defer(context, Alarm.GRACE)
                }
                Action.StopForBattery -> if (fits(deadline, 2 * STATUS_WORST_MS + OFF_WORST_MS)) {
                    stopForBattery(context, settings, name, deadline)
                } else {
                    defer(context, Alarm.BATTERY)
                }
                Action.ContinueBatteryWatch -> armBatteryWatch(context, settings, ownHotspotOn())
                Action.RemindDaemonStart -> Notifier.daemonHint(
                    context,
                    context.getString(R.string.notif_boot_title),
                    context.getString(R.string.notif_boot_text),
                )
                is Action.Skip -> {
                    skip(context, settings, action.reason, name)
                    // Wi-Fi blocks: wait for it to go away (one-shot trigger, see NetworkWatch).
                    if (action.reason == SkipReason.WIFI_CONNECTED) watchForWifiLoss(context, settings, event)
                }
            }
        }
    }

    /**
     * Arms the one-shot network watch. If it fires while Wi-Fi still counts as connected - mostly
     * the handover itself, rarely another app holding cellular - it is re-armed after a growing
     * delay ([NetworkRecheck]): soon at first, so leaving Wi-Fi is noticed within seconds, then
     * spaced out, and after a few attempts PairSpot waits for the next Bluetooth or settings event
     * instead of waking the phone indefinitely. A re-armed watch fires at once if cellular is
     * still in the foreground, otherwise it waits for the next real change without waking.
     */
    private fun watchForWifiLoss(context: Context, settings: AppSettings, event: Event) {
        if (event != Event.NetworkChanged) {
            settings.networkRearms = 0
            NetworkWatch.arm(context)
            return
        }
        val delay = NetworkRecheck.delayMs(settings.networkRearms)
        if (delay != null) {
            settings.networkRearms++
            Alarm.NETWORK_REARM.schedule(context, delay)
        } else {
            Log.i(TAG, "Network watch paused after repeated false triggers")
        }
    }

    /**
     * The battery is only polled while an own hotspot is running and a threshold is set. Before
     * switching on, the level is checked once (engine rule); otherwise nothing wakes the phone.
     */
    private fun armBatteryWatch(context: Context, settings: AppSettings, ownOn: Boolean) {
        if (ownOn && settings.batteryThreshold > 0) Alarm.BATTERY.schedule(context) else Alarm.BATTERY.cancel(context)
    }

    private fun ownHotspotOn(): Boolean = DaemonClient.send(Protocol.CMD_STATUS)?.let { it.isOn && it.owned } == true

    private fun connectedName(settings: AppSettings): String? =
        settings.engineState.connected.firstNotNullOfOrNull { settings.nameOf(it) }

    private fun fits(deadline: Long, worstCaseMs: Long): Boolean =
        deadline - SystemClock.elapsedRealtime() >= worstCaseMs

    private fun defer(context: Context, alarm: Alarm) {
        Log.i(TAG, "Not enough time left for this event, deferred via ${alarm.name}")
        alarm.schedule(context)
    }

    private fun switchOn(context: Context, settings: AppSettings, name: String?, deadline: Long) {
        // Already running (own or the user's): nothing to do and no message. A changed battery
        // threshold still takes effect for an own hotspot.
        val before = DaemonClient.send(Protocol.CMD_STATUS)
        if (before?.isOn == true) {
            armBatteryWatch(context, settings, before.owned)
            return
        }
        var r = DaemonClient.send(Protocol.CMD_ON)
        if (retryable(r) && fits(deadline, RETRY_DELAY_MS + ON_WORST_MS)) {
            Log.i(TAG, "Switching on failed, retrying in 10 s")
            SystemClock.sleep(RETRY_DELAY_MS)
            // If something changed while waiting (device gone, Wi-Fi, airplane mode ...), apply
            // the same rules as the first time.
            if (!stillWantsOn(context, settings)) {
                Log.i(TAG, "Retry dropped, conditions have changed")
                return
            }
            r = DaemonClient.send(Protocol.CMD_ON)
        }
        when {
            r == null -> daemonError(context, settings, name, EventKind.ERROR_DAEMON_MISSING, R.string.notif_daemon_missing)
            r.result == Protocol.RESULT_BAD_VERSION ->
                daemonError(context, settings, name, EventKind.ERROR_DAEMON_OUTDATED, R.string.notif_daemon_outdated)
            r.result == Protocol.RESULT_OK && r.owned -> {
                armBatteryWatch(context, settings, ownOn = true)
                record(settings, EventKind.HOTSPOT_ON, name)
                Notifier.clearProblems(context)
                Notifier.switchedOn(
                    context,
                    if (name != null) context.getString(R.string.notif_on_with_device, name)
                    else context.getString(R.string.notif_on),
                )
            }
            r.result == Protocol.RESULT_OK -> record(settings, EventKind.HOTSPOT_ALREADY_ON, name)
            else -> {
                record(settings, EventKind.ERROR_TETHER, name, errorCode(r))
                Notifier.problem(context, context.getString(R.string.notif_tether_error, errorCode(r)))
            }
        }
    }

    private fun switchOff(context: Context, settings: AppSettings, name: String?, offKind: EventKind, deadline: Long) {
        Alarm.BATTERY.cancel(context)
        val status = DaemonClient.send(Protocol.CMD_STATUS)
        // Not running (e.g. the connection was skipped): nothing to switch off, keep the last event.
        if (status != null && status.result == Protocol.RESULT_OK && !status.isOn) return
        var r = DaemonClient.send(Protocol.CMD_OFF)
        // Switched shortly before (e.g. manual test): retry once after the lock expires.
        if (r?.result == Protocol.RESULT_RATE_LIMITED) {
            if (!fits(deadline, OFF_RATE_LIMIT_WAIT_MS + OFF_WORST_MS)) {
                defer(context, if (offKind == EventKind.HOTSPOT_OFF_BATTERY) Alarm.BATTERY else Alarm.GRACE)
                return
            }
            SystemClock.sleep(OFF_RATE_LIMIT_WAIT_MS)
            r = DaemonClient.send(Protocol.CMD_OFF)
        }
        when {
            // Service gone (e.g. USB debugging toggled): a hotspot started by PairSpot would
            // otherwise stay on unnoticed. With the main switch off PairSpot is deliberately
            // disabled, so no message then.
            r == null -> {
                record(settings, EventKind.ERROR_DAEMON_MISSING, name)
                if (settings.automationEnabled) {
                    Notifier.daemonProblem(context, context.getString(R.string.notif_off_daemon_missing))
                }
            }
            r.result == Protocol.RESULT_OK -> if (status?.owned == true) {
                record(settings, offKind, name)
                Notifier.switchedOff(context, offText(context, settings, offKind, name))
            }
            r.result == Protocol.RESULT_NOT_OWNED -> record(settings, EventKind.OFF_NOT_OWNED, name)
            r.result == Protocol.RESULT_BAD_VERSION ->
                daemonError(context, settings, name, EventKind.ERROR_DAEMON_OUTDATED, R.string.notif_daemon_outdated)
            else -> {
                record(settings, EventKind.ERROR_OFF, name, errorCode(r))
                Notifier.problem(context, context.getString(R.string.notif_off_error, errorCode(r)))
            }
        }
    }

    private fun offText(context: Context, settings: AppSettings, kind: EventKind, name: String?): String = when (kind) {
        EventKind.HOTSPOT_OFF_BLUETOOTH -> context.getString(R.string.notif_off_bluetooth)
        EventKind.HOTSPOT_OFF_BATTERY -> context.getString(R.string.notif_off_battery, settings.batteryThreshold)
        else -> if (name != null) context.getString(R.string.notif_off_with_device, name) else context.getString(R.string.notif_off)
    }

    /**
     * Battery dropped below the threshold: switch off an own running hotspot, otherwise stay quiet.
     * It stays off until a trigger device connects again (no polling while the hotspot is off).
     */
    private fun stopForBattery(context: Context, settings: AppSettings, name: String?, deadline: Long) {
        Alarm.BATTERY.cancel(context)
        if (!ownHotspotOn()) return
        Log.i(TAG, "Battery below threshold, switching off")
        switchOff(context, settings, name, EventKind.HOTSPOT_OFF_BATTERY, deadline)
    }

    private fun stillWantsOn(context: Context, settings: AppSettings): Boolean {
        val now = Environment.conditions(context, settings)
        return Engine.decide(settings.engineState, Event.Reevaluate, settings.triggerAddresses, now)
            .actions.contains(Action.SwitchOn)
    }

    private fun skip(context: Context, settings: AppSettings, reason: SkipReason, name: String?) {
        val kind = when (reason) {
            SkipReason.AUTOMATION_OFF -> EventKind.SKIPPED_AUTOMATION_OFF
            SkipReason.AIRPLANE_MODE -> EventKind.SKIPPED_AIRPLANE
            SkipReason.WIFI_CONNECTED -> EventKind.SKIPPED_WIFI
            SkipReason.MOBILE_DATA_OFF -> EventKind.SKIPPED_MOBILE_DATA
            SkipReason.BATTERY_LOW -> EventKind.SKIPPED_BATTERY
        }
        record(settings, kind, name)
        // Airplane mode, Wi-Fi and disabled automation stay silent.
        when (reason) {
            SkipReason.MOBILE_DATA_OFF -> Notifier.hint(
                context,
                context.getString(R.string.notif_data_off_title),
                context.getString(R.string.notif_data_off_text),
            )
            SkipReason.BATTERY_LOW -> Notifier.hint(
                context,
                context.getString(R.string.notif_battery_title),
                context.getString(R.string.notif_battery_text, settings.batteryThreshold),
            )
            else -> Unit
        }
    }

    private fun daemonError(context: Context, settings: AppSettings, name: String?, kind: EventKind, text: Int) {
        record(settings, kind, name)
        Notifier.daemonProblem(context, context.getString(text))
    }

    private fun record(settings: AppSettings, kind: EventKind, name: String?, code: Int = 0) {
        settings.lastEvent = LastEvent(System.currentTimeMillis(), name, kind, code)
    }

    /** Android's tethering error code, or 100 + result for other daemon refusals. */
    private fun errorCode(r: DaemonClient.Response): Int =
        if (r.result == Protocol.RESULT_TETHER_ERROR) r.errorCode else 100 + r.result

    private fun retryable(r: DaemonClient.Response?): Boolean =
        r == null || r.result == Protocol.RESULT_TETHER_ERROR || r.result == Protocol.RESULT_RATE_LIMITED
}
