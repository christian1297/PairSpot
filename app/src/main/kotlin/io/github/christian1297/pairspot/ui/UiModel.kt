package io.github.christian1297.pairspot.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.christian1297.pairspot.data.LastEvent
import io.github.christian1297.pairspot.data.TriggerDevice

enum class ServiceState { CHECKING, RUNNING, MISSING, OUTDATED }

enum class NotifyKind { ON, OFF, HINTS, ERRORS }

/** Observable UI state; filled by the activity. */
class UiModel {
    var setupDone by mutableStateOf(false)
    var automation by mutableStateOf(true)
    var notifyOn by mutableStateOf(true)
    var notifyOff by mutableStateOf(true)
    var notifyHints by mutableStateOf(true)
    var notifyErrors by mutableStateOf(true)
    var disconnectWifi by mutableStateOf(false)
    var triggers by mutableStateOf(emptyList<TriggerDevice>())
    var connected by mutableStateOf(emptySet<String>())
    var lastEvent by mutableStateOf<LastEvent?>(null)
    var service by mutableStateOf(ServiceState.CHECKING)
    /** Hotspot on according to the daemon. */
    var hotspotOn by mutableStateOf(false)
    var hotspotOwned by mutableStateOf(false)
    var btGranted by mutableStateOf(false)
    var notificationsAllowed by mutableStateOf(false)
    var testResult by mutableStateOf<String?>(null)
    var versionName by mutableStateOf("")
    /** true if Android does not pause the app when unused (permissions are kept). */
    var hibernationExempt by mutableStateOf(true)
    /**
     * true if battery usage is "Unrestricted". Otherwise App Standby can hold back the grace alarm
     * for up to an hour once Android has moved the app to a rarely used bucket.
     */
    var batteryExempt by mutableStateOf(true)
    /** Battery threshold in percent, 0 = off. */
    var batteryThreshold by mutableIntStateOf(0)
    var bluetoothOn by mutableStateOf(true)
    var bondedDevices by mutableStateOf(emptyList<TriggerDevice>())
    /** Status is currently being queried from the service (indicator on the refresh button). */
    var refreshing by mutableStateOf(false)
    /** Counts completed, user-triggered refreshes (for the confirmation). */
    var refreshedCount by mutableIntStateOf(0)
}

interface UiActions {
    fun refresh()
    /** Like [refresh], with visible feedback at the end. */
    fun refreshWithFeedback()
    fun setBatteryThreshold(percent: Int)
    fun setAutomation(enabled: Boolean)
    fun setNotify(kind: NotifyKind, enabled: Boolean)
    fun setDisconnectWifi(enabled: Boolean)
    fun saveTriggers(devices: List<TriggerDevice>)
    fun finishSetup(devices: List<TriggerDevice>)
    fun test(command: Byte)
    fun openAppSettings()
    fun openHibernationSettings()
    fun openBatterySettings()
}
