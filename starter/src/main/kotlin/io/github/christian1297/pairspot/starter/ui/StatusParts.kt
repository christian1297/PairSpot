package io.github.christian1297.pairspot.starter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.starter.R
import io.github.christian1297.pairspot.starter.core.Rules

/** How a requirement looks: met (green check), missing (red cross) or open, not an error (grey). */
private enum class Level { OK, BAD, OPEN }

/** Fixed green: the wallpaper colors of Material You have no reliable green. */
@Composable
private fun successColor() = if (isSystemInDarkTheme()) Color(0xFF6DD58C) else Color(0xFF1B873F)

@Composable
internal fun SectionTitle(text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

/** Compact requirements card: one line per requirement, value on the right. */
@Composable
internal fun RequirementsCard(state: UiState) {
    SectionTitle(R.string.requirements_title)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Requirement(
                if (state.usbDebugging) Level.OK else Level.BAD,
                R.string.status_usb,
                if (state.usbDebugging) R.string.on else R.string.off,
            )
            HorizontalDivider()
            Requirement(
                if (state.pairSpot == Rules.PairSpotState.OK) Level.OK else Level.BAD,
                R.string.status_pairspot,
                when (state.pairSpot) {
                    Rules.PairSpotState.OK -> R.string.pairspot_ok
                    Rules.PairSpotState.MISSING -> R.string.pairspot_missing
                    Rules.PairSpotState.FOREIGN_SIGNER, Rules.PairSpotState.BAD_PATH -> R.string.pairspot_foreign
                },
            )
            HorizontalDivider()
            Requirement(
                when {
                    state.paired -> Level.OK
                    state.pairingExpired -> Level.BAD
                    else -> Level.OPEN
                },
                R.string.status_pairing,
                when {
                    state.paired -> R.string.paired
                    state.pairingExpired -> R.string.pairing_expired
                    else -> R.string.not_paired
                },
            )
            HorizontalDivider()
            // Off is not an error: the Starter asks for it when starting.
            Requirement(
                if (state.wirelessDebugging) Level.OK else Level.OPEN,
                R.string.status_wd,
                if (state.wirelessDebugging) R.string.on else R.string.off,
            )
        }
    }
}

@Composable
private fun Requirement(level: Level, label: Int, value: Int) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val (icon, tint) = when (level) {
            Level.OK -> R.drawable.ic_check_circle to successColor()
            Level.BAD -> R.drawable.ic_cancel to MaterialTheme.colorScheme.error
            Level.OPEN -> R.drawable.ic_circle_open to MaterialTheme.colorScheme.outline
        }
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(20.dp))
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            stringResource(value),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            color = if (level == Level.BAD) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Whether the PairSpot service runs, as PairSpot reports it (null: no answer yet). */
@Composable
internal fun ServiceCard(running: Boolean?) {
    SectionTitle(R.string.service_title)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Requirement(
                if (running == true) Level.OK else Level.OPEN,
                R.string.status_service,
                when (running) {
                    true -> R.string.service_running
                    false -> R.string.service_stopped
                    null -> R.string.service_unknown
                },
            )
        }
    }
}

/** Only for real errors the user has to act on (SPEC 2.8.3): warning, one sentence, maybe a button. */
@Composable
internal fun ActionNeeded(text: Int, button: Int? = null, onButton: () -> Unit = {}) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.ic_warning), null, modifier = Modifier.size(22.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.action_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
                if (button != null) {
                    OutlinedButton(onClick = onButton) { Text(stringResource(button)) }
                }
            }
        }
    }
}

@Composable
internal fun Actions(state: UiState, onStart: () -> Unit, onPair: () -> Unit, onOpenSettings: () -> Unit) {
    when (state.blocker) {
        Rules.Blocker.NO_USB_DEBUGGING -> ActionNeeded(R.string.act_usb, R.string.open_wd, onOpenSettings)
        Rules.Blocker.PAIRSPOT_MISSING -> ActionNeeded(R.string.act_pairspot_missing)
        Rules.Blocker.PAIRSPOT_FOREIGN -> ActionNeeded(R.string.act_pairspot_foreign)
        Rules.Blocker.NOT_PAIRED -> {
            if (state.pairingExpired) ActionNeeded(R.string.act_pairing_expired)
            PairSteps()
            Button(onClick = onPair, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.pair_button)) }
        }
        Rules.Blocker.WIRELESS_DEBUGGING_OFF, null -> {
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                Icon(painterResource(R.drawable.ic_power), null, modifier = Modifier.size(20.dp))
                Text(
                    stringResource(if (state.daemonRunning == true) R.string.restart_button else R.string.start_button),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text(
                stringResource(if (state.wirelessDebugging) R.string.start_hint_wd_on else R.string.start_hint_wd_off),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val PAIR_STEPS = listOf(R.string.pair_step_1, R.string.pair_step_2, R.string.pair_step_3)

/** Pairing steps: one dashed outline per step, the number on a badge in the card color. */
@Composable
private fun PairSteps() {
    SectionTitle(R.string.pair_title)
    val outline = MaterialTheme.colorScheme.outline
    val badge = CardDefaults.cardColors().containerColor
    PAIR_STEPS.forEachIndexed { index, step ->
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    val stroke = 1.5.dp.toPx()
                    drawRoundRect(
                        color = outline,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(16.dp.toPx()),
                        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))),
                    )
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(36.dp).background(badge, CircleShape), contentAlignment = Alignment.Center) {
                Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(stringResource(step), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        }
    }
}

/** Neutral hint card (waiting for Wireless Debugging). */
@Composable
internal fun Explain(text: Int) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Text(stringResource(text), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
