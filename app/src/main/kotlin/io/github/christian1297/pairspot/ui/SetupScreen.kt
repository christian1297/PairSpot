package io.github.christian1297.pairspot.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.R
import io.github.christian1297.pairspot.data.TriggerDevice

private const val SETUP_STEPS = 5
private const val STEP_BLUETOOTH = 1
private const val STEP_NOTIFICATIONS = 2
private const val STEP_BATTERY = 3

/** From this many paired devices on, setup shows a search field. */
private const val SEARCH_FROM_DEVICES = 5
private val PAGE_MARGIN = 24.dp

/** First start: welcome, Bluetooth and trigger devices, notifications, battery usage, service. */
@Composable
internal fun SetupScreen(model: UiModel, actions: UiActions, padding: PaddingValues) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
    var btAsked by rememberSaveable { mutableStateOf(false) }
    val btLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        btAsked = true
        actions.refresh()
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        actions.refresh()
    }
    val btEnableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        actions.refresh()
    }

    Column(Modifier.fillMaxSize().padding(padding)) {
        LinearProgressIndicator(
            progress = { (step + 1) / SETUP_STEPS.toFloat() },
            modifier = Modifier.fillMaxWidth(),
        )
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PAGE_MARGIN, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.setup_step, step + 1, SETUP_STEPS),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            when (step) {
                0 -> StepHeader(R.drawable.ic_notification, R.string.setup_welcome_title, R.string.setup_welcome_text)
                STEP_BLUETOOTH -> {
                    StepHeader(R.drawable.ic_bluetooth, R.string.setup_bt_title, R.string.setup_bt_text)
                    when {
                        !model.btGranted -> {
                            Button(onClick = { btLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) }) {
                                Text(stringResource(R.string.button_grant))
                            }
                            if (btAsked) PermissionDenied(actions)
                        }
                        !model.bluetoothOn -> {
                            StatusLine(
                                R.drawable.ic_warning,
                                stringResource(R.string.bluetooth_off_setup),
                                MaterialTheme.colorScheme.error,
                            )
                            Button(onClick = { btEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }) {
                                Text(stringResource(R.string.button_bluetooth_on))
                            }
                        }
                        else -> SetupDeviceList(model.bondedDevices, selected) { address ->
                            selected = if (address in selected) selected - address else selected + address
                        }
                    }
                }
                STEP_NOTIFICATIONS -> {
                    StepHeader(R.drawable.ic_notifications, R.string.setup_notif_title, R.string.setup_notif_text)
                    if (model.notificationsAllowed) {
                        StatusLine(R.drawable.ic_check_circle, stringResource(R.string.permission_granted))
                    } else {
                        Button(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text(stringResource(R.string.button_grant))
                        }
                    }
                }
                STEP_BATTERY -> {
                    StepHeader(R.drawable.ic_battery, R.string.setup_battery_title, R.string.setup_battery_text)
                    if (model.batteryExempt) {
                        StatusLine(R.drawable.ic_check_circle, stringResource(R.string.battery_unrestricted))
                    } else {
                        Button(onClick = actions::openBatterySettings) { Text(stringResource(R.string.button_open_settings)) }
                    }
                }
                else -> {
                    StepHeader(R.drawable.ic_service, R.string.setup_daemon_title, R.string.setup_daemon_text)
                    ServiceLine(model.service)
                    OutlinedButton(onClick = actions::refresh) { Text(stringResource(R.string.button_check_again)) }
                }
            }
        }
        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step > 0) {
                TextButton(onClick = { step-- }) { Text(stringResource(R.string.button_back)) }
            } else {
                Spacer(Modifier.size(1.dp))
            }
            when (step) {
                SETUP_STEPS - 1 -> Button(onClick = {
                    actions.finishSetup(model.bondedDevices.filter { it.address in selected })
                }) { Text(stringResource(R.string.button_finish)) }
                // Selecting no trigger device is allowed; it can be done later.
                STEP_BLUETOOTH -> Button(onClick = { step++ }, enabled = model.btGranted) {
                    Text(stringResource(R.string.button_next))
                }
                // Optional: without the exemption PairSpot still works, only switching off can be late.
                // Skipping is the quiet button, so "Open settings" stays the main action of the page.
                STEP_BATTERY -> if (model.batteryExempt) {
                    Button(onClick = { step++; actions.refresh() }) { Text(stringResource(R.string.button_next)) }
                } else {
                    TextButton(onClick = { step++; actions.refresh() }) { Text(stringResource(R.string.button_skip)) }
                }
                else -> Button(onClick = { step++; actions.refresh() }) { Text(stringResource(R.string.button_next)) }
            }
        }
    }
}

/** Paired devices with an optional search field; the list runs edge to edge. */
@Composable
private fun SetupDeviceList(
    devices: List<TriggerDevice>,
    selected: List<String>,
    onToggle: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    if (devices.size > SEARCH_FROM_DEVICES) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    DeviceList(
        filterDevices(devices, query),
        selected.toSet(),
        filtered = query.isNotBlank(),
        modifier = Modifier.layout { measurable, constraints ->
            // Stretch the list beyond the page margin to full width.
            val extra = PAGE_MARGIN.roundToPx() * 2
            val placeable = measurable.measure(
                constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra),
            )
            layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
        },
        onToggle = onToggle,
    )
}

@Composable
private fun StepHeader(@DrawableRes icon: Int, @StringRes title: Int, @StringRes text: Int) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.padding(16.dp).size(32.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
    Text(stringResource(title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun PermissionDenied(actions: UiActions) {
    Text(stringResource(R.string.permission_denied_hint), color = MaterialTheme.colorScheme.error)
    OutlinedButton(onClick = actions::openAppSettings) { Text(stringResource(R.string.button_app_settings)) }
}
