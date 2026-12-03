package io.github.christian1297.pairspot.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.R

private class Hero(
    @param:DrawableRes val icon: Int,
    @param:StringRes val title: Int,
    val text: String,
    val container: Color,
    val content: Color,
)

/** Large status card at the top: the essentials at a glance. The first matching state wins. */
@Composable
internal fun StatusHero(model: UiModel) {
    val scheme = MaterialTheme.colorScheme
    val connectedNames = model.triggers.filter { it.address in model.connected }.joinToString { it.name }
    val hero = when {
        model.service == ServiceState.MISSING -> Hero(
            R.drawable.ic_warning, R.string.hero_service_missing, stringResource(R.string.hero_service_missing_text),
            scheme.errorContainer, scheme.onErrorContainer,
        )
        model.service == ServiceState.OUTDATED -> Hero(
            R.drawable.ic_warning, R.string.hero_service_outdated, stringResource(R.string.hero_service_outdated_text),
            scheme.errorContainer, scheme.onErrorContainer,
        )
        model.service == ServiceState.CHECKING -> Hero(
            R.drawable.ic_service, R.string.hero_checking, "",
            scheme.surfaceContainerHigh, scheme.onSurface,
        )
        model.hotspotOn -> Hero(
            R.drawable.ic_notification, R.string.hero_on,
            stringResource(if (model.hotspotOwned) R.string.hero_on_owned else R.string.hero_on_manual),
            scheme.primaryContainer, scheme.onPrimaryContainer,
        )
        !model.bluetoothOn -> Hero(
            R.drawable.ic_bluetooth, R.string.hero_bluetooth_off, stringResource(R.string.hero_bluetooth_off_text),
            scheme.surfaceContainerHigh, scheme.onSurface,
        )
        model.triggers.isEmpty() -> Hero(
            R.drawable.ic_bluetooth, R.string.hero_no_triggers, stringResource(R.string.hero_no_triggers_text),
            scheme.surfaceContainerHigh, scheme.onSurface,
        )
        !model.automation -> Hero(
            R.drawable.ic_power, R.string.hero_automation_off, stringResource(R.string.hero_automation_off_text),
            scheme.surfaceContainerHigh, scheme.onSurface,
        )
        connectedNames.isNotEmpty() -> Hero(
            R.drawable.ic_bluetooth, R.string.hero_off, stringResource(R.string.hero_connected_off, connectedNames),
            scheme.tertiaryContainer, scheme.onTertiaryContainer,
        )
        else -> Hero(
            R.drawable.ic_check_circle, R.string.hero_ready, stringResource(R.string.hero_ready_text),
            scheme.secondaryContainer, scheme.onSecondaryContainer,
        )
    }

    Card(colors = CardDefaults.cardColors(containerColor = hero.container, contentColor = hero.content)) {
        Row(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = hero.content.copy(alpha = 0.12f)) {
                Icon(
                    painterResource(hero.icon),
                    contentDescription = null,
                    modifier = Modifier.padding(14.dp).size(36.dp),
                    tint = hero.content,
                )
            }
            Spacer(Modifier.size(16.dp))
            // Constant height: an invisible title plus two text lines reserve the space, so the card
            // does not jump when the state changes; the actual text is centered within it.
            Box(contentAlignment = Alignment.CenterStart) {
                Column(Modifier.alpha(0f)) {
                    Text(" ", style = MaterialTheme.typography.titleLarge)
                    Text(" ", style = MaterialTheme.typography.bodyMedium, minLines = 2)
                }
                Column {
                    Text(stringResource(hero.title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    if (hero.text.isNotEmpty()) Text(hero.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
