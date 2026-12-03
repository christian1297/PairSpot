package io.github.christian1297.pairspot.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.R


/** Card with a title row (optional action on the right) and content. */
@Composable
internal fun SectionCard(
    title: String,
    action: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                )
                action?.invoke()
            }
            content()
        }
    }
}

/**
 * List row with a switch. The whole row is the toggle (one touch target, one accessibility
 * node); the switch itself only shows the state. Greyed out when not [enabled].
 */
@Composable
internal fun SwitchItem(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    ListItem(
        checked = checked,
        onCheckedChange = onChange,
        enabled = enabled,
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        colors = transparentListItemColors(),
    ) { Text(title) }
}

@Composable
internal fun NotifyChip(@StringRes label: Int, selected: Boolean, onChange: (Boolean) -> Unit) {
    FilterChip(
        selected = selected,
        onClick = { onChange(!selected) },
        label = { Text(stringResource(label)) },
        leadingIcon = if (selected) {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp)) }
        } else {
            null
        },
    )
}

@Composable
internal fun WarningItem(title: String, text: String, onClick: () -> Unit) {
    ListItem(
        supportingContent = { Text(text) },
        leadingContent = { Icon(painterResource(R.drawable.ic_warning), contentDescription = null) },
        trailingContent = { TextButton(onClick = onClick) { Text(stringResource(R.string.button_open)) } },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = MaterialTheme.colorScheme.onErrorContainer,
            supportingColor = MaterialTheme.colorScheme.onErrorContainer,
            leadingIconColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) { Text(title, fontWeight = FontWeight.SemiBold) }
}

/** List rows sit on cards, so they draw no background of their own. */
@Composable
internal fun transparentListItemColors() = ListItemDefaults.colors(containerColor = Color.Transparent)

@Composable
internal fun StatusLine(@DrawableRes icon: Int, text: String, color: Color = MaterialTheme.colorScheme.primary) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, tint = color)
        Spacer(Modifier.size(8.dp))
        Text(text, color = color, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun ServiceLine(state: ServiceState) {
    when (state) {
        ServiceState.RUNNING -> StatusLine(R.drawable.ic_check_circle, stringResource(R.string.service_running_long))
        ServiceState.CHECKING -> StatusLine(R.drawable.ic_service, stringResource(R.string.service_checking))
        ServiceState.MISSING -> StatusLine(
            R.drawable.ic_warning, stringResource(R.string.hero_service_missing_text), MaterialTheme.colorScheme.error,
        )
        ServiceState.OUTDATED -> StatusLine(
            R.drawable.ic_warning, stringResource(R.string.hero_service_outdated_text), MaterialTheme.colorScheme.error,
        )
    }
}
