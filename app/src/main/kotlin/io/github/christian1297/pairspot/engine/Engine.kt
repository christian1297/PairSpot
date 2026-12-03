package io.github.christian1297.pairspot.engine

/**
 * Decision logic of PairSpot (SPEC 2.6). Pure function without Android dependencies.
 *
 * Takes the stored state, an event, the selected trigger devices and the current conditions
 * and returns the new state plus the actions to execute. The controller executes the
 * actions; the daemon decides whether a hotspot is "own".
 */
object Engine {

    fun decide(
        state: EngineState,
        event: Event,
        triggers: Set<String>,
        conditions: Conditions,
    ): Decision = when (event) {
        is Event.DeviceConnected -> {
            if (event.address !in triggers) {
                Decision(state)
            } else {
                val newState = state.copy(connected = state.connected + event.address)
                Decision(newState, listOf(Action.CancelGrace) + switchOnOrSkip(conditions))
            }
        }

        is Event.DeviceDisconnected -> {
            if (event.address !in state.connected) {
                Decision(state)
            } else {
                val newState = state.copy(connected = state.connected - event.address)
                val actions = if (newState.connected.isEmpty()) listOf(Action.ScheduleGrace) else emptyList()
                Decision(newState, actions)
            }
        }

        Event.GraceExpired ->
            if (state.connected.isEmpty()) Decision(state, listOf(Action.SwitchOff)) else Decision(state)

        Event.NetworkChanged, Event.Reevaluate ->
            if (state.connected.isEmpty()) Decision(state) else Decision(state, switchOnOrSkip(conditions))

        Event.Boot ->
            Decision(
                EngineState(),
                buildList {
                    add(Action.CancelGrace)
                    if (triggers.isNotEmpty()) add(Action.RemindDaemonStart)
                },
            )

        // Force stop ended: alarms and connection state are lost. Start over and switch off
        // an own hotspot that may still be running after the grace period.
        Event.StateLost ->
            Decision(EngineState(), if (state.connected.isNotEmpty()) listOf(Action.ScheduleGrace) else emptyList())

        // Bluetooth on the phone off: Android does not reliably report the disconnect. All
        // devices count as disconnected, an own hotspot goes off immediately (no grace period).
        Event.BluetoothOff ->
            if (state.connected.isEmpty()) {
                Decision(state)
            } else {
                Decision(EngineState(), listOf(Action.CancelGrace, Action.SwitchOff))
            }

        // Battery threshold changed: only adjust the battery watch, never switch on by itself.
        Event.ThresholdChanged ->
            if (state.connected.isEmpty()) Decision(state) else Decision(state, listOf(Action.ContinueBatteryWatch))

        // Periodic battery check, only armed while an own hotspot is running and a threshold is set.
        Event.BatteryCheck -> when {
            state.connected.isEmpty() -> Decision(state)
            conditions.batteryBlocked -> Decision(state, listOf(Action.StopForBattery))
            else -> Decision(state, listOf(Action.ContinueBatteryWatch))
        }

        is Event.TriggersChanged -> {
            val remaining = state.connected intersect event.triggers
            val actions =
                if (state.connected.isNotEmpty() && remaining.isEmpty()) listOf(Action.ScheduleGrace) else emptyList()
            Decision(state.copy(connected = remaining), actions)
        }
    }

    /** Rule 1 from SPEC 2.6, in the order of the checks. */
    private fun switchOnOrSkip(c: Conditions): List<Action> = listOf(
        when {
            !c.automationEnabled -> Action.Skip(SkipReason.AUTOMATION_OFF)
            c.airplaneMode -> Action.Skip(SkipReason.AIRPLANE_MODE)
            c.wifiConnected && !c.disconnectWifi -> Action.Skip(SkipReason.WIFI_CONNECTED)
            c.mobileDataEnabled == false -> Action.Skip(SkipReason.MOBILE_DATA_OFF)
            c.batteryBlocked -> Action.Skip(SkipReason.BATTERY_LOW)
            else -> Action.SwitchOn
        },
    )
}

/** Persistent state: currently connected trigger devices (addresses). */
data class EngineState(val connected: Set<String> = emptySet())

/** Snapshot of the environment at decision time. */
data class Conditions(
    val automationEnabled: Boolean = true,
    val airplaneMode: Boolean = false,
    /** null = unknown (query not possible): do not block. */
    val mobileDataEnabled: Boolean? = true,
    val wifiConnected: Boolean = false,
    /** Setting: switch on even on Wi-Fi (Android disconnects Wi-Fi in that case). */
    val disconnectWifi: Boolean = false,
    /** Battery threshold applies. */
    val batteryBlocked: Boolean = false,
)

sealed interface Event {
    data class DeviceConnected(val address: String) : Event
    data class DeviceDisconnected(val address: String) : Event
    /** Network change, e.g. Wi-Fi gone: check switching on again. */
    data object NetworkChanged : Event
    data object GraceExpired : Event
    data object Boot : Event
    /** App was force-stopped and started again (not a real reboot). */
    data object StateLost : Event
    /** Bluetooth on the phone was switched off. */
    data object BluetoothOff : Event
    /** Periodic battery check (see Alarm.BATTERY). */
    data object BatteryCheck : Event
    /** Setting changed (automation on, Wi-Fi behavior): check switching on again. */
    data object Reevaluate : Event
    /** Battery threshold changed in the app. */
    data object ThresholdChanged : Event
    data class TriggersChanged(val triggers: Set<String>) : Event
}

sealed interface Action {
    data object SwitchOn : Action
    data object SwitchOff : Action
    data object ScheduleGrace : Action
    data object CancelGrace : Action
    data object RemindDaemonStart : Action
    /** Battery below threshold: switch off an own hotspot (silently if none is running). */
    data object StopForBattery : Action
    /** Battery still fine: check again later, as long as an own hotspot is running. */
    data object ContinueBatteryWatch : Action
    data class Skip(val reason: SkipReason) : Action
}

enum class SkipReason { AUTOMATION_OFF, AIRPLANE_MODE, WIFI_CONNECTED, MOBILE_DATA_OFF, BATTERY_LOW }

data class Decision(val state: EngineState, val actions: List<Action> = emptyList())

/**
 * Waiting for Wi-Fi to go away (SPEC ADR-21): the one-shot network watch reports cellular as a
 * foreground network, but Wi-Fi still counts as connected. Usually that is the moment of the
 * handover itself (both networks are briefly up, or Wi-Fi is weak but not yet gone), so the first
 * re-check comes soon; later ones are spaced out so that a real false trigger (another app holding
 * cellular while Wi-Fi stays) wakes the phone only a few times.
 */
object NetworkRecheck {
    private val delaysMs = longArrayOf(15_000L, 60_000L, 5 * 60_000L)

    /** Delay before re-check number [attempt] (0-based), or null when PairSpot stops waiting. */
    fun delayMs(attempt: Int): Long? = delaysMs.getOrNull(attempt)
}
