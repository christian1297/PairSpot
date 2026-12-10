package io.github.christian1297.pairspot.starter.ui

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.starter.R
import io.github.christian1297.pairspot.starter.Store
import io.github.christian1297.pairspot.starter.core.Status.Hero
import io.github.christian1297.pairspot.starter.core.Status.Work
import io.github.christian1297.pairspot.starter.ui.UiState.Note

/** What the screen can ask the activity to do. */
interface StarterActions {
    fun start()
    fun cancel()
    fun openWirelessDebugging()
    fun openDeveloperOptions()
    fun openWifiSettings()
    fun openNoteSettings(note: Note)
    fun openPairSpot()
    fun pair()
    fun cancelPairing()
    fun forgetPairing()
}

internal enum class Page { MAIN, HELP, LICENSES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StarterApp(state: UiState, actions: StarterActions) {
    var page by rememberSaveable { mutableStateOf(Page.MAIN) }
    BackHandler(enabled = page != Page.MAIN) { page = Page.MAIN }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            when (page) {
                                Page.MAIN -> R.string.app_name
                                Page.HELP -> R.string.help_button
                                Page.LICENSES -> R.string.licenses_title
                            },
                        ),
                    )
                },
                navigationIcon = {
                    if (page != Page.MAIN) {
                        IconButton(onClick = { page = Page.MAIN }) {
                            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                        }
                    }
                },
            )
        },
    ) { padding ->
        // Material "shared axis X": deeper pages slide in from the right, back goes the other way.
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val shift = { width: Int -> (if (forward) width else -width) / 10 }
                (slideInHorizontally(tween(300)) { shift(it) } + fadeIn(tween(300))) togetherWith
                    (slideOutHorizontally(tween(300)) { -shift(it) } + fadeOut(tween(150)))
            },
            label = "page",
        ) { target ->
            when (target) {
                Page.MAIN -> MainScreen(padding, state, actions) { page = it }
                Page.HELP -> HelpScreen(padding, state.paired, actions::forgetPairing)
                Page.LICENSES -> LicensesScreen(padding)
            }
        }

    }
}

@Composable
private fun PageColumn(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

// --- main screen: status card, hints, one main action, at most one card, footer ---

@Composable
private fun MainScreen(padding: PaddingValues, state: UiState, actions: StarterActions, onOpen: (Page) -> Unit) =
    PageColumn(padding) {
        val hero = state.hero
        // Open while not paired, unless something blocks pairing anyway. Not tied to short-lived states
        // like "Checking", so it does not fold and unfold on the way.
        val guideOpenByDefault = !state.paired && hero !in setOf(Hero.USB_OFF, Hero.PAIRSPOT_MISSING, Hero.PAIRSPOT_FOREIGN, Hero.PAIRSPOT_BAD_PATH)
        // Here, not in the guide: survives the fade below and recreation.
        var guideExpanded by rememberSaveable(guideOpenByDefault) { mutableStateOf(guideOpenByDefault) }
        StatusHero(heroModel(state))
        // Everything below the card changes as one block with a short fade through; the size change
        // is animated too, so the footer glides instead of jumping. Rendered from the target state only.
        AnimatedContent(
            targetState = state,
            contentKey = { it.layoutKey() },
            transitionSpec = { fadeThrough() using SizeTransform(clip = false) },
            label = "details",
        ) { s ->
            val h = s.hero
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Warnings(s, actions)
                Hints(s, h, actions)
                MainActions(s, h, actions)
                if (s.setupStep == null && s.work == Work.IDLE) s.lastStart?.let { LastStartCard(it) }
                // Always at hand, last before the footer, so it does not jump between states.
                PairGuide(guideExpanded) { guideExpanded = it }
            }
        }
        Footer(state.version, onOpen, Modifier.align(Alignment.CenterHorizontally))
    }

/** What decides the content below the status card; texts that only change in place are left out. */
private fun UiState.layoutKey() = listOf(
    hero, paired, note, wifiConnected, pairingMayHaveExpired, wirelessDebugging, wdLeftOnFromPairing, work == Work.SEARCHING,
    lastStart, setupStep == null && work == Work.IDLE,
)


@Composable
private fun heroModel(state: UiState): HeroModel {
    val scheme = MaterialTheme.colorScheme
    val overline = state.setupStep?.let { stringResource(R.string.setup_step, it) }

    @Composable
    fun neutral(icon: Int, title: Int, text: String? = null, progress: Boolean = false) = HeroModel(
        icon, stringResource(title), text, scheme.surfaceContainerHigh, scheme.onSurface, progress, overline,
    )

    @Composable
    fun problem(title: Int, text: String? = null) = HeroModel(
        R.drawable.ic_warning, stringResource(title), text, scheme.errorContainer, scheme.onErrorContainer,
        overline = overline, urgent = true,
    )

    return when (state.hero) {
        Hero.USB_OFF -> problem(R.string.hero_usb_off)
        Hero.PAIRSPOT_MISSING -> problem(R.string.hero_pairspot_missing)
        Hero.PAIRSPOT_FOREIGN, Hero.PAIRSPOT_BAD_PATH -> problem(R.string.hero_pairspot_foreign)
        Hero.PREPARING_PAIRING -> neutral(R.drawable.ic_link, R.string.hero_preparing_pairing, progress = true)
        Hero.PAIRING -> neutral(R.drawable.ic_link, R.string.hero_pairing)
        Hero.WAITING_FOR_WD -> neutral(R.drawable.ic_wifi, R.string.hero_wd_off)
        Hero.STARTING -> neutral(
            R.drawable.ic_power,
            R.string.hero_starting,
            stringResource(
                when (state.work) {
                    Work.SEARCHING -> R.string.work_searching
                    Work.AUTHENTICATING -> R.string.work_auth
                    Work.CONFIRMING -> R.string.work_confirming
                    else -> R.string.work_starting
                },
            ),
            progress = true,
        )
        Hero.CHECKING -> neutral(R.drawable.ic_service, R.string.hero_checking)
        Hero.FAILED -> problem(R.string.hero_failed, state.failure?.let { failureText(it) })
        Hero.RUNNING -> HeroModel(
            R.drawable.ic_check_circle, stringResource(R.string.hero_running), null,
            scheme.secondaryContainer, scheme.onSecondaryContainer,
        )
        Hero.NEW_PAIRING -> HeroModel(
            R.drawable.ic_link_off, stringResource(R.string.hero_new_pairing), null,
            scheme.tertiaryContainer, scheme.onTertiaryContainer, overline = overline,
        )
        Hero.NOT_PAIRED -> neutral(R.drawable.ic_link, R.string.hero_not_paired)
        // Neutral, not an error: after every reboot this is the normal case (SPEC 2.8.10).
        Hero.STOPPED -> neutral(R.drawable.ic_power, R.string.hero_stopped)
        Hero.UNKNOWN -> neutral(R.drawable.ic_service, R.string.hero_unknown)
    }
}

/** Problems that block the next step, each with a way to fix it where Android offers one. */
@Composable
private fun Warnings(state: UiState, actions: StarterActions) {
    val note = state.note?.takeIf { it.warning } ?: return
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        val open: (() -> Unit)? = when (note) {
            Note.NOTIFICATIONS_DENIED, Note.LOCAL_NETWORK_DENIED -> { { actions.openNoteSettings(note) } }
            Note.WD_NOT_SWITCHED_OFF -> actions::openWirelessDebugging
            else -> null
        }
        WarningItem(stringResource(noteText(note)), open)
    }
}

/** One line of the hints card; [action] is a text button on the same line. */
private class HintLine(
    @param:DrawableRes val icon: Int,
    val title: String,
    val detail: String? = null,
    val action: String? = null,
    val onAction: () -> Unit = {},
)

/**
 * What is missing and what is worth knowing, in one calm card (the counterpart of the red warnings):
 * first what is missing now, then what the last action left, then background knowledge.
 */
@Composable
private fun Hints(state: UiState, hero: Hero, actions: StarterActions) {
    val lines = mutableListOf<HintLine>()
    // Wireless debugging needs a Wi-Fi network: said before the user runs into it.
    val needsWifi = hero in setOf(Hero.STOPPED, Hero.UNKNOWN, Hero.WAITING_FOR_WD, Hero.NOT_PAIRED, Hero.NEW_PAIRING, Hero.PAIRING)
    val noWifi = needsWifi && !state.wifiConnected
    if (noWifi) {
        lines += HintLine(
            R.drawable.ic_wifi_off, stringResource(R.string.hint_no_wifi), stringResource(R.string.hint_no_wifi_detail),
            stringResource(R.string.button_wifi), actions::openWifiSettings,
        )
    }
    when (hero) {
        Hero.USB_OFF -> {
            lines += HintLine(R.drawable.ic_usb, stringResource(R.string.hint_usb))
            lines += HintLine(R.drawable.ic_info, stringResource(R.string.hint_build_number))
        }
        Hero.PAIRSPOT_MISSING -> lines += HintLine(R.drawable.ic_info, stringResource(R.string.hint_pairspot_missing))
        Hero.PAIRSPOT_FOREIGN -> lines += HintLine(R.drawable.ic_info, stringResource(R.string.hint_pairspot_foreign))
        Hero.PAIRSPOT_BAD_PATH -> lines += HintLine(R.drawable.ic_info, stringResource(R.string.hint_pairspot_bad_path))
        Hero.WAITING_FOR_WD -> if (!noWifi) lines += HintLine(R.drawable.ic_info, stringResource(R.string.hint_wd_off))
        Hero.RUNNING -> if (!state.paired) lines += HintLine(R.drawable.ic_info, stringResource(R.string.hint_running_not_paired))
        else -> Unit
    }
    // Wireless Debugging on while nothing needs it: an open door, so always said. Not while pairing or
    // starting (needed then), and not next to the red warning that already says it.
    val wdIdle = hero in setOf(Hero.RUNNING, Hero.STOPPED, Hero.UNKNOWN, Hero.FAILED)
    if (state.wirelessDebugging && wdIdle && state.note != Note.WD_NOT_SWITCHED_OFF) {
        lines += HintLine(
            R.drawable.ic_info,
            stringResource(R.string.hint_wd_on),
            stringResource(if (state.wdLeftOnFromPairing) R.string.hint_wd_from_pairing_detail else R.string.hint_wd_on_detail),
            stringResource(R.string.button_open),
            actions::openWirelessDebugging,
        )
    }

    // Without Wi-Fi, "still off" only repeats the cause shown above.
    state.note?.takeIf { !it.warning && !(it == Note.WD_STILL_OFF && noWifi) }?.let {
        lines += HintLine(R.drawable.ic_info, stringResource(noteText(it)))
    }
    if ((hero == Hero.STOPPED || hero == Hero.UNKNOWN) && state.pairingMayHaveExpired) {
        lines += HintLine(R.drawable.ic_schedule, stringResource(R.string.hint_maybe_expired))
    }
    if (lines.isEmpty()) return
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(vertical = 4.dp)) {
            lines.forEachIndexed { i, line ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant)
                HintItem(line.icon, line.title, line.detail, line.action, line.onAction)
            }
        }
    }
}


/** One filled main action, optionally one quieter second one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainActions(state: UiState, hero: Hero, actions: StarterActions) {
    var main: Pair<Int, () -> Unit>? = null
    var second: Pair<Int, () -> Unit>? = null
    when (hero) {
        Hero.USB_OFF -> main = R.string.button_developer_options to actions::openDeveloperOptions
        Hero.PAIRING -> {
            main = R.string.button_open_wd to actions::openWirelessDebugging
            second = R.string.cancel to actions::cancelPairing
        }
        Hero.WAITING_FOR_WD -> {
            main = R.string.button_open_wd to actions::openWirelessDebugging
            second = R.string.cancel to actions::cancel
        }
        // Cancel only while searching: after unlocking, the start has to switch Wireless Debugging off.
        Hero.STARTING -> if (state.work == Work.SEARCHING) second = R.string.cancel to actions::cancel
        Hero.FAILED -> main = R.string.button_retry to actions::start
        Hero.RUNNING -> {
            main = R.string.open_pairspot to actions::openPairSpot
            second = if (state.paired) R.string.button_restart to actions::start else R.string.pair_button to actions::pair
        }
        Hero.NEW_PAIRING, Hero.NOT_PAIRED -> main = R.string.pair_button to actions::pair
        Hero.STOPPED, Hero.UNKNOWN -> main = R.string.start_button to actions::start
        else -> Unit
    }
    if (main == null && second == null) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        main?.let { (label, onClick) -> Button(onClick = onClick) { Text(stringResource(label)) } }
        second?.let { (label, onClick) ->
            if (main == null) OutlinedButton(onClick = onClick) { Text(stringResource(label)) }
            else TextButton(onClick = onClick) { Text(stringResource(label)) }
        }
    }
}

private fun noteText(note: Note): Int = when (note) {
    Note.NOTIFICATIONS_DENIED -> R.string.note_notifications_denied
    Note.LOCAL_NETWORK_DENIED -> R.string.note_local_network_denied
    Note.KEY_FAILED -> R.string.note_key_failed
    Note.NO_SETTINGS -> R.string.note_no_settings
    Note.WD_NOT_SWITCHED_OFF -> R.string.note_wd_not_switched_off
    Note.PAIRING_RUNNING -> R.string.note_pairing_running
    Note.UNLOCK_CANCELED -> R.string.note_unlock_canceled
    Note.UNLOCK_FAILED -> R.string.note_unlock_failed
    Note.UNLOCK_EXPIRED -> R.string.note_unlock_expired
    Note.WD_STILL_OFF -> R.string.note_wd_still_off
    Note.PAIRING_DELETED -> R.string.note_pairing_deleted
}

/** "How to pair": can be folded, so it stays at hand when pairing again. */
@Composable
private fun PairGuide(expanded: Boolean, onExpand: (Boolean) -> Unit) {
    // Arrow and content move with the same timing.
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(GUIDE_MS), label = "arrow")
    val title = stringResource(R.string.guide_title)
    val state = stringResource(if (expanded) R.string.guide_expanded else R.string.guide_collapsed)
    SectionCard(
        title = title,
        action = {
            IconButton(
                onClick = { onExpand(!expanded) },
                modifier = Modifier.semantics { stateDescription = state },
            ) {
                Icon(painterResource(R.drawable.ic_expand_more), contentDescription = title, modifier = Modifier.rotate(rotation))
            }
        },
    ) {
        AnimatedVisibility(
            expanded,
            enter = expandVertically(tween(GUIDE_MS)) + fadeIn(tween(GUIDE_MS)),
            exit = shrinkVertically(tween(GUIDE_MS)) + fadeOut(tween(GUIDE_MS / 2)),
        ) {

            Column(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(R.string.guide_step_1, R.string.guide_step_2, R.string.guide_step_3).forEachIndexed { i, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${i + 1}.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(step), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun LastStartCard(last: Store.LastStart) {
    val context = LocalContext.current
    // "Yesterday, 21:15"; older than a week as a date.
    val time = DateUtils.getRelativeDateTimeString(
        context, last.time, DateUtils.DAY_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0,
    ).toString()
    val outcome = when (last.outcome) {
        Store.Outcome.STARTED -> stringResource(R.string.outcome_started)
        Store.Outcome.RESTARTED -> stringResource(R.string.outcome_restarted)
        Store.Outcome.NOT_CONFIRMED -> stringResource(R.string.outcome_not_confirmed)
        Store.Outcome.NO_SERVICE -> stringResource(R.string.outcome_no_service)
        Store.Outcome.HASH_MISMATCH -> stringResource(R.string.outcome_hash)
        Store.Outcome.DAEMON_NOT_UP -> stringResource(R.string.outcome_daemon)
        Store.Outcome.FAILED -> stringResource(R.string.outcome_failed, last.reason.orEmpty())
    }
    SectionCard(title = stringResource(R.string.last_start_title)) {
        ListItem(
            supportingContent = { Text(time) },
            leadingContent = { Icon(painterResource(R.drawable.ic_history), contentDescription = null) },
            colors = transparentListItemColors(),
        ) { Text(outcome) }
    }
}

/** Links to help and licenses, version: like the footer of PairSpot, scrolls with the content. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Footer(version: String, onOpen: (Page) -> Unit, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            TextButton(onClick = { onOpen(Page.HELP) }) { Text(stringResource(R.string.help_button)) }
            TextButton(onClick = { onOpen(Page.LICENSES) }) { Text(stringResource(R.string.licenses_title)) }
        }
        Text(
            stringResource(R.string.version, version),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 16.dp),
        )
    }
}

// --- help and licenses ---

private val HELP = listOf(
    R.string.help_what_title to R.string.help_what_text,
    R.string.help_needs_title to R.string.help_needs_text,
    R.string.help_pair_title to R.string.help_pair_text,
    R.string.help_safety_title to R.string.help_safety_text,
    R.string.forget_title to R.string.forget_text,
)

/** "How the Starter works", with "Delete pairing" at the end (rarely needed, so not on the main page). */
@Composable
private fun HelpScreen(padding: PaddingValues, paired: Boolean, onForget: () -> Unit) = PageColumn(padding) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    HELP.forEach { (title, text) ->
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
    }
    if (paired) {
        OutlinedButton(onClick = { confirm = true }) { Text(stringResource(R.string.forget_button)) }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.forget_button)) },
            text = { Text(stringResource(R.string.forget_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirm = false; onForget() }) { Text(stringResource(R.string.forget_yes)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private const val GUIDE_MS = 250

private val PARAGRAPH_BREAK = Regex("\\n\\s*\\n")

/** Own license (MIT) and the Apache 2.0 text of AndroidX, BoringSSL and the AOSP-based ADB code. */
@Composable
private fun LicensesScreen(padding: PaddingValues) = PageColumn(padding) {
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

@Composable
private fun failureText(failure: Failure): String = when (failure.kind) {
    Failure.Kind.NO_SERVICE -> stringResource(R.string.fail_no_service)
    Failure.Kind.HASH_MISMATCH -> stringResource(R.string.fail_hash)
    Failure.Kind.DAEMON_NOT_UP -> stringResource(R.string.fail_daemon)
    Failure.Kind.NOT_CONFIRMED -> stringResource(R.string.fail_not_confirmed)
    Failure.Kind.OTHER -> stringResource(R.string.fail_other, failure.reason.orEmpty())
}
