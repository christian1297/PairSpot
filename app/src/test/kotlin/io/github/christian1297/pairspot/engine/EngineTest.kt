package io.github.christian1297.pairspot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {
    private val a = "AA:AA:AA:AA:AA:AA"
    private val b = "BB:BB:BB:BB:BB:BB"
    private val foreign = "CC:CC:CC:CC:CC:CC"
    private val triggers = setOf(a, b)
    private val ok = Conditions()

    private fun decide(state: EngineState, event: Event, c: Conditions = ok) =
        Engine.decide(state, event, triggers, c)

    @Test
    fun triggerConnectSwitchesOn() {
        val d = decide(EngineState(), Event.DeviceConnected(a))
        assertEquals(setOf(a), d.state.connected)
        assertEquals(listOf(Action.CancelGrace, Action.SwitchOn), d.actions)
    }

    @Test
    fun foreignDeviceIsIgnored() {
        val d = decide(EngineState(), Event.DeviceConnected(foreign))
        assertEquals(emptySet<String>(), d.state.connected)
        assertTrue(d.actions.isEmpty())
        assertTrue(decide(EngineState(), Event.DeviceDisconnected(foreign)).actions.isEmpty())
    }

    @Test
    fun lastDisconnectSchedulesGraceOnly() {
        val d = decide(EngineState(setOf(a)), Event.DeviceDisconnected(a))
        assertTrue(d.state.connected.isEmpty())
        assertEquals(listOf(Action.ScheduleGrace), d.actions)
    }

    @Test
    fun secondDeviceKeepsHotspot() {
        val d = decide(EngineState(setOf(a, b)), Event.DeviceDisconnected(a))
        assertEquals(setOf(b), d.state.connected)
        assertTrue(d.actions.isEmpty())
    }

    @Test
    fun reconnectWithinGraceCancelsIt() {
        val afterDisconnect = decide(EngineState(setOf(a)), Event.DeviceDisconnected(a)).state
        val d = decide(afterDisconnect, Event.DeviceConnected(a))
        assertEquals(Action.CancelGrace, d.actions.first())
    }

    @Test
    fun graceExpiredSwitchesOffOnlyWhenNothingConnected() {
        assertEquals(listOf(Action.SwitchOff), decide(EngineState(), Event.GraceExpired).actions)
        assertTrue(decide(EngineState(setOf(a)), Event.GraceExpired).actions.isEmpty())
    }

    @Test
    fun duplicateConnectIsHarmless() {
        val d = decide(EngineState(setOf(a)), Event.DeviceConnected(a))
        assertEquals(setOf(a), d.state.connected)
        assertEquals(listOf(Action.CancelGrace, Action.SwitchOn), d.actions) // daemon is idempotent
    }

    @Test
    fun skipReasonsInPriorityOrder() {
        fun skip(c: Conditions) = decide(EngineState(), Event.DeviceConnected(a), c).actions.last()
        assertEquals(Action.Skip(SkipReason.AUTOMATION_OFF),
            skip(Conditions(automationEnabled = false, airplaneMode = true)))
        assertEquals(Action.Skip(SkipReason.AIRPLANE_MODE),
            skip(Conditions(airplaneMode = true, wifiConnected = true)))
        assertEquals(Action.Skip(SkipReason.WIFI_CONNECTED),
            skip(Conditions(wifiConnected = true, mobileDataEnabled = false)))
        assertEquals(Action.Skip(SkipReason.MOBILE_DATA_OFF), skip(Conditions(mobileDataEnabled = false)))
        assertEquals(Action.Skip(SkipReason.BATTERY_LOW), skip(Conditions(batteryBlocked = true)))
        assertEquals(Action.SwitchOn, skip(Conditions(mobileDataEnabled = null)))
    }

    @Test
    fun skippedConnectStillTracksDevice() {
        val d = decide(EngineState(), Event.DeviceConnected(a), Conditions(wifiConnected = true))
        assertEquals(setOf(a), d.state.connected)
    }

    @Test
    fun wifiLossWhileConnectedSwitchesOn() {
        assertEquals(listOf(Action.SwitchOn), decide(EngineState(setOf(a)), Event.NetworkChanged).actions)
        assertTrue(decide(EngineState(), Event.NetworkChanged).actions.isEmpty())
        assertEquals(
            listOf(Action.Skip(SkipReason.WIFI_CONNECTED)),
            decide(EngineState(setOf(a)), Event.NetworkChanged, Conditions(wifiConnected = true)).actions,
        )
    }

    @Test
    fun enablingAutomationWhileConnectedSwitchesOn() {
        assertEquals(listOf(Action.SwitchOn), decide(EngineState(setOf(a)), Event.Reevaluate).actions)
        assertTrue(decide(EngineState(), Event.Reevaluate).actions.isEmpty())
    }

    @Test
    fun bootResetsStateAndReminds() {
        val d = decide(EngineState(setOf(a)), Event.Boot)
        assertTrue(d.state.connected.isEmpty())
        assertEquals(listOf(Action.CancelGrace, Action.RemindDaemonStart), d.actions)
        val unconfigured = Engine.decide(EngineState(), Event.Boot, emptySet(), ok)
        assertEquals(listOf(Action.CancelGrace), unconfigured.actions)
    }

    @Test
    fun removingConnectedTriggerSchedulesGrace() {
        val d = decide(EngineState(setOf(a)), Event.TriggersChanged(setOf(b)))
        assertTrue(d.state.connected.isEmpty())
        assertEquals(listOf(Action.ScheduleGrace), d.actions)
        val keep = decide(EngineState(setOf(a, b)), Event.TriggersChanged(setOf(b)))
        assertEquals(setOf(b), keep.state.connected)
        assertTrue(keep.actions.isEmpty())
    }

    @Test
    fun disconnectWifiSettingSwitchesOnDespiteWifi() {
        val c = Conditions(wifiConnected = true, disconnectWifi = true)
        assertEquals(Action.SwitchOn, decide(EngineState(), Event.DeviceConnected(a), c).actions.last())
        // Airplane mode and mobile data still take precedence.
        assertEquals(
            Action.Skip(SkipReason.AIRPLANE_MODE),
            decide(EngineState(), Event.DeviceConnected(a), c.copy(airplaneMode = true)).actions.last(),
        )
        assertEquals(
            Action.Skip(SkipReason.MOBILE_DATA_OFF),
            decide(EngineState(), Event.DeviceConnected(a), c.copy(mobileDataEnabled = false)).actions.last(),
        )
    }

    @Test
    fun stateLostClearsConnectedAndSchedulesGrace() {
        val d = decide(EngineState(setOf(a)), Event.StateLost)
        assertTrue(d.state.connected.isEmpty())
        assertEquals(listOf(Action.ScheduleGrace), d.actions)
        assertTrue(decide(EngineState(), Event.StateLost).actions.isEmpty())
    }

    @Test
    fun bluetoothOffSwitchesOffImmediately() {
        val d = decide(EngineState(setOf(a, b)), Event.BluetoothOff)
        assertTrue(d.state.connected.isEmpty())
        assertEquals(listOf(Action.CancelGrace, Action.SwitchOff), d.actions)
        assertTrue(decide(EngineState(), Event.BluetoothOff).actions.isEmpty())
    }

    @Test
    fun batteryCheckStopsOrContinuesOnlyWhileConnected() {
        val low = ok.copy(batteryBlocked = true)
        assertTrue(decide(EngineState(), Event.BatteryCheck, low).actions.isEmpty())
        val connected = EngineState(setOf(a))
        assertEquals(listOf(Action.StopForBattery), decide(connected, Event.BatteryCheck, low).actions)
        assertEquals(listOf(Action.ContinueBatteryWatch), decide(connected, Event.BatteryCheck).actions)
        assertEquals(connected, decide(connected, Event.BatteryCheck, low).state)
    }

    @Test
    fun thresholdChangeNeverSwitchesOn() {
        val connected = decide(EngineState(setOf(a)), Event.ThresholdChanged)
        assertEquals(listOf(Action.ContinueBatteryWatch), connected.actions)
        assertTrue(decide(EngineState(), Event.ThresholdChanged).actions.isEmpty())
    }

    @Test
    fun networkRecheckStartsSoonThenBacksOffAndStops() {
        assertEquals(15_000L, NetworkRecheck.delayMs(0))
        assertEquals(60_000L, NetworkRecheck.delayMs(1))
        assertEquals(300_000L, NetworkRecheck.delayMs(2))
        assertEquals(null, NetworkRecheck.delayMs(3))
        assertEquals(null, NetworkRecheck.delayMs(-1))
    }
}
