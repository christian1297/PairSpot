package io.github.christian1297.pairspot.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.R
import io.github.christian1297.pairspot.daemon.Protocol
import io.github.christian1297.pairspot.data.EventKind
import io.github.christian1297.pairspot.data.LastEvent

/** Main screen after setup: status, main switch, trigger devices, last event, settings. */
@Composable
internal fun MainScreen(model: UiModel, actions: UiActions, padding: PaddingValues, onOpen: (Page) -> Unit) {
    var editTriggers by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StatusHero(model)
        WarningsCard(model, actions)
        AutomationCard(model, actions)
        TriggersCard(model, onEdit = { editTriggers = true })
        LastEventCard(model.lastEvent)
        SectionCard(title = stringResource(R.string.settings_title)) {
            SwitchItem(
                icon = R.drawable.ic_wifi,
                title = stringResource(R.string.disconnect_wifi),
                subtitle = stringResource(R.string.disconnect_wifi_hint),
                checked = model.disconnectWifi,
                onChange = actions::setDisconnectWifi,
            )
            BatteryThresholdItem(model.batteryThreshold, actions::setBatteryThreshold)
        }
        NotificationsCard(model, actions)
        ManualCard(model.testResult, actions)
        Footer(model.versionName, onOpen, Modifier.align(Alignment.CenterHorizontally))
    }

    if (editTriggers) {
        val bondedAddresses = model.bondedDevices.map { it.address }.toSet()
        // Trigger devices that are no longer paired stay visible until deselected (SPEC 4.6).
        // With Bluetooth off the paired list is empty: then show only the stored ones.
        val unpaired = if (model.bluetoothOn) model.triggers.filter { it.address !in bondedAddresses } else emptyList()
        TriggerDialog(
            devices = if (model.bluetoothOn) model.bondedDevices + unpaired else model.triggers,
            unpaired = unpaired.map { it.address }.toSet(),
            initial = model.triggers.map { it.address }.toSet(),
            onDismiss = { editTriggers = false },
            onSave = { chosen ->
                actions.saveTriggers(chosen)
                editTriggers = false
            },
        )
    }
}

/** One entry of the warnings card. */
private class Warning(val title: String, val text: String, val onClick: () -> Unit)

/**
 * Missing Bluetooth permission, app hibernation or battery optimization, in one card with a
 * divider between the entries; hidden when everything is fine.
 */
@Composable
private fun WarningsCard(model: UiModel, actions: UiActions) {
    val warnings = buildList {
        if (!model.btGranted) {
            add(Warning(stringResource(R.string.warn_bt_title), stringResource(R.string.warn_bt_text), actions::openAppSettings))
        }
        if (!model.hibernationExempt) {
            add(
                Warning(
                    stringResource(R.string.warn_hibernation_title),
                    stringResource(R.string.warn_hibernation_text),
                    actions::openHibernationSettings,
                ),
            )
        }
        if (!model.batteryExempt) {
            add(
                Warning(
                    stringResource(R.string.warn_battery_title),
                    stringResource(R.string.warn_battery_text),
                    actions::openBatterySettings,
                ),
            )
        }
    }
    if (warnings.isEmpty()) return
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        warnings.forEachIndexed { index, warning ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = DIVIDER_ALPHA),
                )
            }
            WarningItem(warning.title, warning.text, warning.onClick)
        }
    }
}

/** Dividers in the warnings card: visible on the error color without competing with the text. */
private const val DIVIDER_ALPHA = 0.2f

/** Main switch, greyed out while no trigger device is selected. */
@Composable
private fun AutomationCard(model: UiModel, actions: UiActions) {
    val canAutomate = model.triggers.isNotEmpty()
    val active = model.automation && canAutomate
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        SwitchItem(
            icon = R.drawable.ic_power,
            title = stringResource(R.string.automation),
            subtitle = null,
            checked = active,
            onChange = actions::setAutomation,
            enabled = canAutomate,
        )
    }
}

@Composable
private fun TriggersCard(model: UiModel, onEdit: () -> Unit) {
    SectionCard(
        title = stringResource(R.string.triggers_title),
        action = {
            TextButton(onClick = onEdit) {
                Icon(painterResource(R.drawable.ic_edit), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.button_edit))
            }
        },
    ) {
        if (model.triggers.isEmpty()) {
            Text(
                stringResource(R.string.triggers_none),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        model.triggers.forEach { device ->
            val connected = device.address in model.connected
            ListItem(
                supportingContent = {
                    Text(stringResource(if (connected) R.string.trigger_connected else R.string.trigger_not_connected))
                },
                leadingContent = {
                    Icon(
                        painterResource(R.drawable.ic_bluetooth),
                        contentDescription = null,
                        tint = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                colors = transparentListItemColors(),
            ) { Text(device.name) }
        }
    }
}

@Composable
private fun LastEventCard(event: LastEvent?) {
    SectionCard(title = stringResource(R.string.last_event_title)) {
        ListItem(
            supportingContent = event?.let {
                {
                    Text(
                        DateUtils.formatDateTime(
                            LocalContext.current,
                            it.timeMillis,
                            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
                        ),
                    )
                }
            },
            leadingContent = { Icon(painterResource(R.drawable.ic_history), contentDescription = null) },
            colors = transparentListItemColors(),
        ) { Text(if (event == null) stringResource(R.string.last_event_none) else eventText(event)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotificationsCard(model: UiModel, actions: UiActions) {
    SectionCard(title = stringResource(R.string.notifications_title)) {
        if (!model.notificationsAllowed) {
            ListItem(
                leadingContent = {
                    Icon(painterResource(R.drawable.ic_warning), null, tint = MaterialTheme.colorScheme.error)
                },
                trailingContent = {
                    TextButton(onClick = actions::openAppSettings) { Text(stringResource(R.string.button_open)) }
                },
                colors = transparentListItemColors(),
            ) { Text(stringResource(R.string.notifications_blocked)) }
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            Text(stringResource(R.string.notify_hint), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NotifyChip(R.string.notify_on, model.notifyOn) { actions.setNotify(NotifyKind.ON, it) }
                NotifyChip(R.string.notify_off, model.notifyOff) { actions.setNotify(NotifyKind.OFF, it) }
                NotifyChip(R.string.notify_hints, model.notifyHints) { actions.setNotify(NotifyKind.HINTS, it) }
                NotifyChip(R.string.notify_errors, model.notifyErrors) { actions.setNotify(NotifyKind.ERRORS, it) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualCard(testResult: String?, actions: UiActions) {
    SectionCard(title = stringResource(R.string.manual_title)) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.manual_hint), style = MaterialTheme.typography.bodyMedium)
            // Wraps to two lines with large fonts or narrow displays.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { actions.test(Protocol.CMD_ON) }) { Text(stringResource(R.string.button_on)) }
                OutlinedButton(onClick = { actions.test(Protocol.CMD_OFF) }) { Text(stringResource(R.string.button_off)) }
            }
            testResult?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Links to help and licenses, version. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Footer(versionName: String, onOpen: (Page) -> Unit, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            TextButton(onClick = { onOpen(Page.HELP) }) { Text(stringResource(R.string.button_help)) }
            TextButton(onClick = { onOpen(Page.LICENSES) }) { Text(stringResource(R.string.button_licenses)) }
        }
        Text(
            stringResource(R.string.about_version, versionName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 16.dp),
        )
    }
}

@Composable
private fun eventText(event: LastEvent): String {
    val name = event.deviceName ?: stringResource(R.string.event_device_unknown)
    val res = when (event.kind) {
        EventKind.HOTSPOT_ON -> R.string.event_hotspot_on
        EventKind.HOTSPOT_ALREADY_ON -> R.string.event_hotspot_already_on
        EventKind.HOTSPOT_OFF -> R.string.event_hotspot_off
        EventKind.HOTSPOT_OFF_BLUETOOTH -> R.string.event_hotspot_off_bluetooth
        EventKind.HOTSPOT_OFF_BATTERY -> R.string.event_hotspot_off_battery
        EventKind.OFF_NOT_OWNED -> R.string.event_off_not_owned
        EventKind.SKIPPED_AUTOMATION_OFF -> R.string.event_skipped_automation
        EventKind.SKIPPED_AIRPLANE -> R.string.event_skipped_airplane
        EventKind.SKIPPED_WIFI -> R.string.event_skipped_wifi
        EventKind.SKIPPED_MOBILE_DATA -> R.string.event_skipped_data
        EventKind.SKIPPED_BATTERY -> R.string.event_skipped_battery
        EventKind.ERROR_DAEMON_MISSING -> R.string.event_error_daemon_missing
        EventKind.ERROR_DAEMON_OUTDATED -> R.string.event_error_daemon_outdated
        EventKind.ERROR_TETHER -> R.string.event_error_tether
        EventKind.ERROR_OFF -> R.string.event_error_off
    }
    return stringResource(res, name, event.code)
}
