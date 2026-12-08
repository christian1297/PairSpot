package io.github.christian1297.pairspot.starter.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.starter.R
import io.github.christian1297.pairspot.starter.core.Rules

internal enum class Screen { MAIN, HELP, LICENSES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StarterApp(
    state: UiState,
    onStart: () -> Unit,
    onCancelWait: () -> Unit,
    onOpenWirelessDebugging: () -> Unit,
    onPair: () -> Unit,
    onOpenPairSpot: () -> Unit,
    onForgetPairing: () -> Unit,
) {
    var screen by rememberSaveable { mutableStateOf(Screen.MAIN) }
    BackHandler(enabled = screen != Screen.MAIN) {
        screen = Screen.MAIN
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            when (screen) {
                                Screen.MAIN -> R.string.app_name
                                Screen.HELP -> R.string.help_button
                                Screen.LICENSES -> R.string.licenses_title
                            },
                        ),
                    )
                },
                navigationIcon = {
                    if (screen != Screen.MAIN) {
                        IconButton(onClick = { screen = Screen.MAIN }) {
                            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                        }
                    }
                },
            )
        },
    ) { padding ->
        when (screen) {
            Screen.MAIN -> MainScreen(
                padding, state, onStart, onCancelWait, onOpenWirelessDebugging, onPair, onOpenPairSpot, onForgetPairing,
            ) { screen = it }
            Screen.HELP -> HelpScreen(padding)
            Screen.LICENSES -> LicensesScreen(padding)
        }
    }
}

@Composable
private fun Page(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

@Composable
private fun MainScreen(
    padding: PaddingValues,
    state: UiState,
    onStart: () -> Unit,
    onCancelWait: () -> Unit,
    onOpenWirelessDebugging: () -> Unit,
    onPair: () -> Unit,
    onOpenPairSpot: () -> Unit,
    onForgetPairing: () -> Unit,
    onOpen: (Screen) -> Unit,
) = Column(Modifier.fillMaxSize().padding(padding)) {
    // Content scrolls, the footer stays at the bottom.
    Column(
        Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        RequirementsCard(state)
        // Also when not paired: the service may have been started from the PC.
        if (state.pairSpot == Rules.PairSpotState.OK) ServiceCard(state.daemonRunning)
        when (state.phase) {
            UiState.Phase.IDLE -> Actions(state, onStart, onPair, onOpenWirelessDebugging)
            UiState.Phase.WAITING_FOR_WD -> WaitingForWd(onOpenWirelessDebugging, onCancelWait)
            else -> Busy(state.phase)
        }
        state.message?.let { message ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(message, style = MaterialTheme.typography.bodyLarge)
                    if (state.started) {
                        Button(onClick = onOpenPairSpot) { Text(stringResource(R.string.open_pairspot)) }
                    }
                }
            }
        }
        if (state.message == null) {
            state.lastResult?.let {
                Text(stringResource(R.string.last_result, it), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Footer(state, onOpen, onForgetPairing)
}

/** Links to help, licenses and "delete pairing", version: like the footer of PairSpot. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Footer(state: UiState, onOpen: (Screen) -> Unit, onForgetPairing: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            TextButton(onClick = { onOpen(Screen.HELP) }) { Text(stringResource(R.string.help_button)) }
            TextButton(onClick = { onOpen(Screen.LICENSES) }) { Text(stringResource(R.string.licenses_title)) }
            if (state.paired) {
                TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.forget_button)) }
            }
        }
        Text(
            stringResource(R.string.version, state.version),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.forget_button)) },
            text = { Text(stringResource(R.string.forget_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirm = false; onForgetPairing() }) { Text(stringResource(R.string.forget_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun WaitingForWd(onOpen: () -> Unit, onCancel: () -> Unit) {
    Explain(R.string.waiting_for_wd)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onOpen) { Text(stringResource(R.string.open_wd)) }
        OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun Busy(phase: UiState.Phase) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(24.dp))
        Text(
            stringResource(
                when (phase) {
                    UiState.Phase.SEARCHING -> R.string.busy_searching
                    UiState.Phase.AUTHENTICATING -> R.string.busy_auth
                    UiState.Phase.PREPARING_PAIRING -> R.string.busy_key
                    else -> R.string.busy_starting
                },
            ),
        )
    }
}

private val HELP = listOf(
    R.string.help_what_title to R.string.help_what_text,
    R.string.help_needs_title to R.string.help_needs_text,
    R.string.help_pair_title to R.string.help_pair_text,
    R.string.help_safety_title to R.string.help_safety_text,
    R.string.forget_title to R.string.forget_text,
)

/** "How the Starter works". */
@Composable
private fun HelpScreen(padding: PaddingValues) = Page(padding) {
    HELP.forEach { (title, text) ->
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
    }
}

private val PARAGRAPH_BREAK = Regex("\\n\\s*\\n")

/** Own license (MIT) and the Apache 2.0 text of AndroidX, BoringSSL and the AOSP-based ADB code. */
@Composable
private fun LicensesScreen(padding: PaddingValues) = Page(padding) {
    val resources = LocalResources.current
    val paragraphs = remember(resources) {
        resources.openRawResource(R.raw.apache_2_0).bufferedReader().use { it.readText() }
            .split(PARAGRAPH_BREAK)
            .map { paragraph -> paragraph.lines().joinToString(" ") { it.trim() }.trim() }
            .filter { it.isNotEmpty() }
    }
    Text(stringResource(R.string.licenses_intro), style = MaterialTheme.typography.bodyLarge)
    Text(stringResource(R.string.licenses_components), style = MaterialTheme.typography.bodyLarge)
    HorizontalDivider()
    paragraphs.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
}
