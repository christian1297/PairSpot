package io.github.christian1297.pairspot.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.christian1297.pairspot.R
import io.github.christian1297.pairspot.data.TriggerDevice

/**
 * Full-screen selection of the trigger devices, with search. Saving an empty selection is
 * allowed; the main switch is then greyed out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TriggerDialog(
    devices: List<TriggerDevice>,
    unpaired: Set<String>,
    initial: Set<String>,
    onDismiss: () -> Unit,
    onSave: (List<TriggerDevice>) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(initial.toList()) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.button_cancel))
                        }
                    },
                    title = {
                        if (searching) {
                            SearchField(query, onChange = { query = it })
                        } else {
                            Text(stringResource(R.string.triggers_title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            searching = !searching
                            if (!searching) query = ""
                        }) {
                            Icon(
                                painterResource(if (searching) R.drawable.ic_close else R.drawable.ic_search),
                                stringResource(R.string.button_search),
                            )
                        }
                        TextButton(onClick = { onSave(devices.filter { it.address in selected }) }) {
                            Text(stringResource(R.string.button_save))
                        }
                    },
                )
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
                Text(
                    pluralStringResource(R.plurals.selected_count, selected.size, selected.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                DeviceList(
                    filterDevices(devices, query),
                    selected.toSet(),
                    unpaired = unpaired,
                    filtered = query.isNotBlank(),
                ) { address ->
                    selected = if (address in selected) selected - address else selected + address
                }
            }
        }
    }
}

/** Selectable device list; devices in [unpaired] are marked as no longer paired. */
@Composable
internal fun DeviceList(
    devices: List<TriggerDevice>,
    selected: Set<String>,
    modifier: Modifier = Modifier,
    unpaired: Set<String> = emptySet(),
    filtered: Boolean = false,
    onToggle: (String) -> Unit,
) {
    if (devices.isEmpty()) {
        Text(
            stringResource(if (filtered) R.string.search_no_match else R.string.no_bonded_devices),
            modifier = Modifier.padding(16.dp),
        )
        return
    }
    Column(modifier) {
        devices.forEach { device ->
            val notPaired = device.address in unpaired
            ListItem(
                checked = device.address in selected,
                onCheckedChange = { onToggle(device.address) },
                supportingContent = {
                    if (notPaired) {
                        Text(stringResource(R.string.device_not_paired), color = MaterialTheme.colorScheme.error)
                    } else {
                        Text(device.address)
                    }
                },
                leadingContent = { Icon(painterResource(R.drawable.ic_bluetooth), contentDescription = null) },
                // The row is the toggle; the checkbox only shows the state.
                trailingContent = { Checkbox(checked = device.address in selected, onCheckedChange = null) },
                colors = transparentListItemColors(),
            ) { Text(device.name) }
        }
    }
}

internal fun filterDevices(devices: List<TriggerDevice>, query: String): List<TriggerDevice> {
    val q = query.trim()
    if (q.isEmpty()) return devices
    return devices.filter { it.name.contains(q, ignoreCase = true) || it.address.contains(q, ignoreCase = true) }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(stringResource(R.string.search_hint)) },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}
